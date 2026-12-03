package dev.riley.jarvis.ui.signin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.riley.jarvis.data.hub.HubAuth
import dev.riley.jarvis.data.hub.HubClient
import dev.riley.jarvis.data.hub.HubIn
import dev.riley.jarvis.data.hub.HubLink
import dev.riley.jarvis.data.hub.HubOut
import dev.riley.jarvis.data.hub.PasskeyResult
import dev.riley.jarvis.data.hub.Passkeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Which sign-in screen to show. [Done] means the app itself. */
enum class SignInStage { Connecting, Unreachable, CreatePin, ConfirmPin, EnterPin, AddPasskey, Done }

data class SignInUi(
    val stage: SignInStage = SignInStage.Connecting,
    /** How many digits are typed (the digits themselves stay in the ViewModel). */
    val typed: Int = 0,
    /** One line under the dots: a wrong PIN, a lock, a passkey that didn't work. */
    val message: String? = null,
    /** A passkey can sign in: the hub has one and allows them. */
    val passkeyReady: Boolean = false,
    /** Waiting on the hub or the passkey prompt; the keypad ignores taps. */
    val busy: Boolean = false,
    /** The socket's own reason when the hub can't be reached. */
    val linkReason: String? = null,
)

/**
 * Sign-in to the hub, as PROTOCOL.md lays it out: the first time, Riley sets a 4-digit PIN
 * (typed twice); after that the PIN or a passkey signs in. Right after a PIN sign-in, if the
 * hub takes passkeys and has none yet, the app offers to add one for this phone.
 */
class SignInViewModel(private val hub: HubClient) : ViewModel() {
    private val local = MutableStateFlow(Local())
    private var digits = ""
    private var firstPin = ""

    private data class Local(
        val typed: Int = 0,
        val confirming: Boolean = false,
        val message: String? = null,
        val busy: Boolean = false,
        /** Signed in with the PIN in this run, so the passkey offer may show. */
        val pinSignIn: Boolean = false,
        val offerClosed: Boolean = false,
        val autoPrompted: Boolean = false,
    )

    val ui: StateFlow<SignInUi> = combine(hub.link, hub.auth, local) { link, auth, l -> build(link, auth, l) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SignInUi())

    /**
     * The state as it is right now. [ui] is built by a coroutine and can trail a step behind,
     * for instance while the hub's thread is updating it, so key taps read this instead:
     * otherwise a fast second PIN could land on the "create" step and the mismatch is missed.
     */
    private fun current(): SignInUi = build(hub.link.value, hub.auth.value, local.value)

    init {
        hub.start()
        // A failed try clears the dots and says why.
        viewModelScope.launch {
            hub.auth.collect { auth ->
                if (auth is HubAuth.SignedOut && auth.lastFail != null) {
                    digits = ""
                    local.update { it.copy(typed = 0, busy = false, message = failText(auth.lastFail)) }
                }
            }
        }
    }

    private fun build(link: HubLink, auth: HubAuth, l: Local): SignInUi {
        val info = hub.authInfo
        val passkeyReady = info != null && info.passkeyOn && info.passkeyCount > 0
        val stage = when (auth) {
            is HubAuth.SignedIn -> {
                val offer = l.pinSignIn && !l.offerClosed && info != null && info.passkeyOn && info.passkeyCount == 0
                if (offer) SignInStage.AddPasskey else SignInStage.Done
            }
            is HubAuth.SignedOut -> when {
                !auth.info.pinSet && l.confirming -> SignInStage.ConfirmPin
                !auth.info.pinSet -> SignInStage.CreatePin
                else -> SignInStage.EnterPin
            }
            HubAuth.Checking -> if (link is HubLink.Offline && link.attempt > 0) SignInStage.Unreachable else SignInStage.Connecting
        }
        val offline = link as? HubLink.Offline
        return SignInUi(
            stage = stage,
            typed = l.typed,
            message = l.message,
            passkeyReady = passkeyReady,
            busy = l.busy,
            linkReason = offline?.reason?.takeIf { offline.attempt > 0 },
        )
    }

    fun onDigit(d: Char) {
        val s = current()
        if (s.busy || digits.length >= 4 || !d.isDigit()) return
        if (s.stage != SignInStage.CreatePin && s.stage != SignInStage.ConfirmPin && s.stage != SignInStage.EnterPin) return
        digits += d
        local.update { it.copy(typed = digits.length, message = null) }
        if (digits.length == 4) submit(s.stage)
    }

    fun onBackspace() {
        if (current().busy || digits.isEmpty()) return
        digits = digits.dropLast(1)
        local.update { it.copy(typed = digits.length) }
    }

    private fun submit(stage: SignInStage) {
        val pin = digits
        digits = ""
        when (stage) {
            SignInStage.CreatePin -> {
                firstPin = pin
                local.update { it.copy(typed = 0, confirming = true) }
            }
            SignInStage.ConfirmPin -> {
                if (pin != firstPin) {
                    firstPin = ""
                    local.update { it.copy(typed = 0, confirming = false, message = "Those didn't match. Start again.") }
                } else {
                    firstPin = ""
                    sendPin(HubOut.PinFirst(pin))
                }
            }
            SignInStage.EnterPin -> sendPin(HubOut.Pin(pin))
            else -> Unit
        }
    }

    private fun sendPin(out: HubOut) {
        val before = hub.auth.value
        local.update { it.copy(busy = true, typed = 4, pinSignIn = true) }
        if (!hub.send(out)) {
            local.update { it.copy(busy = false, typed = 0, message = NOT_CONNECTED) }
            return
        }
        viewModelScope.launch {
            // The answer moves the sign-in on: signed in, or signed out with this try's failure.
            val moved = withTimeoutOrNull(10_000) { hub.auth.first { it != before } }
            if (moved == null) local.update { it.copy(typed = 0, message = NO_ANSWER) }
            local.update { it.copy(busy = false) }
        }
    }

    /** Shows the passkey prompt once, when the PIN screen first appears and a passkey is ready. */
    fun autoPrompt(passkeys: Passkeys) {
        val s = current()
        if (s.stage != SignInStage.EnterPin || !s.passkeyReady || local.value.autoPrompted) return
        local.update { it.copy(autoPrompted = true) }
        usePasskey(passkeys)
    }

    fun usePasskey(passkeys: Passkeys) {
        if (current().busy) return
        local.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val options = request(HubOut.PasskeyStart) { it is HubIn.PasskeyOptions }
            if (options !is HubIn.PasskeyOptions) return@launch done(options)
            when (val r = passkeys.get(options.optionsJson)) {
                is PasskeyResult.Ok -> done(request(HubOut.PasskeyFinish(r.json)) { it is HubIn.AuthOk })
                PasskeyResult.Cancelled -> done(null, quiet = true)
                is PasskeyResult.Failed -> done(null, r.message)
            }
        }
    }

    fun addPasskey(passkeys: Passkeys, name: String) {
        if (current().busy) return
        local.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val options = request(HubOut.PasskeyAddStart) { it is HubIn.PasskeyAddOptions }
            if (options !is HubIn.PasskeyAddOptions) return@launch done(options)
            when (val r = passkeys.create(options.optionsJson)) {
                is PasskeyResult.Ok -> {
                    val answer = request(HubOut.PasskeyAddFinish(r.json, name)) { it is HubIn.PasskeyAdded }
                    if (answer is HubIn.PasskeyAdded) local.update { it.copy(busy = false, offerClosed = true) }
                    else done(answer)
                }
                PasskeyResult.Cancelled -> done(null, quiet = true)
                is PasskeyResult.Failed -> done(null, r.message)
            }
        }
    }

    /**
     * Ends a passkey step. [answer] is what the hub said: an auth.fail gets its own words, no
     * answer at all says so, and anything else needs no line.
     */
    private fun done(answer: HubIn?, message: String? = null, quiet: Boolean = false) {
        val line = when {
            message != null -> message
            quiet -> null
            answer is HubIn.AuthFail -> failText(answer)
            answer == null -> NO_ANSWER
            else -> null
        }
        local.update { it.copy(busy = false, message = line) }
    }

    fun skipPasskey() = local.update { it.copy(offerClosed = true, message = null) }

    fun retry() = hub.retryNow()

    /**
     * Sends [out] and waits up to 10 seconds for the frame [wanted] picks, or an auth.fail.
     * Listens before sending, so a fast answer isn't missed. Null when it couldn't be sent or
     * nothing came back.
     */
    private suspend fun request(out: HubOut, wanted: (HubIn) -> Boolean): HubIn? = withTimeoutOrNull(10_000) {
        hub.frames
            .onSubscription { if (!hub.send(out)) emit(NotSent) }
            .first { it === NotSent || wanted(it) || it is HubIn.AuthFail }
            .takeIf { it !== NotSent }
    }

    companion object {
        private const val NOT_CONNECTED = "Not connected to the hub. Try again in a moment."
        private const val NO_ANSWER = "The hub didn't answer. Try again."
        private val NotSent = HubIn.Unknown("not sent")
        private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

        /** One line for Riley about a failed try, in plain words. */
        fun failText(fail: HubIn.AuthFail, zone: ZoneId = ZoneId.systemDefault()): String? = when (fail.reason) {
            "wrong_pin" -> when (val left = fail.triesLeft) {
                null -> "Wrong PIN."
                1 -> "Wrong PIN. 1 try left before it locks for 15 minutes."
                else -> "Wrong PIN. $left tries left."
            }
            "locked" -> {
                val at = fail.lockedUntil?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(zone).format(clock) }.getOrNull() }
                if (at != null) "Too many wrong tries. Locked until $at." else "Too many wrong tries. Locked for 15 minutes."
            }
            "resume_expired" -> null
            "passkey_failed" -> "That passkey didn't check out. Use your PIN."
            else -> fail.text
        }
    }
}
