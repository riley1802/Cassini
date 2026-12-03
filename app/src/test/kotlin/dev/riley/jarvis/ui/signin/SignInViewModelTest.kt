package dev.riley.jarvis.ui.signin

import dev.riley.jarvis.MainDispatcherRule
import dev.riley.jarvis.data.hub.FakeHub
import dev.riley.jarvis.data.hub.HubClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SignInViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var hub: FakeHub
    private lateinit var vm: SignInViewModel

    private fun start(fake: FakeHub) {
        hub = fake
        vm = SignInViewModel(HubClient(scope, hub.start(), backoffMs = listOf(50)))
    }

    @After fun tearDown() {
        if (::hub.isInitialized) hub.close()
        scope.cancel()
    }

    private fun stage(s: SignInStage) = runBlocking { withTimeout(5_000) { vm.ui.first { it.stage == s } } }

    private fun type(pin: String) = pin.forEach(vm::onDigit)

    @Test
    fun firstPinIsTypedTwiceThenSignsIn() {
        start(FakeHub(pinSet = false))
        stage(SignInStage.CreatePin)
        type("2580")
        stage(SignInStage.ConfirmPin)
        type("2580")
        // The hub takes passkeys and has none, so the app offers to add one.
        stage(SignInStage.AddPasskey)
        assertEquals("2580", hub.next().getString("pin"))
        vm.skipPasskey()
        stage(SignInStage.Done)
    }

    @Test
    fun aMismatchStartsAgain() {
        start(FakeHub(pinSet = false))
        stage(SignInStage.CreatePin)
        type("1111")
        type("2222")
        val ui = stage(SignInStage.CreatePin)
        assertEquals("Those didn't match. Start again.", ui.message)
    }

    /**
     * Typing the second PIN straight after the first used to land on the "create" step now and
     * then (3 runs in 150 here), because key taps read a state that can trail a step behind.
     */
    @Test
    fun aFastMismatchIsNeverMissed() {
        var missed = 0
        repeat(300) {
            val runScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val fake = FakeHub(pinSet = false)
            val model = SignInViewModel(HubClient(runScope, fake.start(), backoffMs = listOf(50)))
            try {
                runBlocking { withTimeout(5_000) { model.ui.first { it.stage == SignInStage.CreatePin } } }
                "1111".forEach(model::onDigit)
                "2222".forEach(model::onDigit)
                val seen = runBlocking {
                    withTimeoutOrNull(2_000) { model.ui.first { it.stage == SignInStage.CreatePin && it.message != null } }
                }
                if (seen == null) missed++
            } finally {
                fake.close()
                runScope.cancel()
            }
        }
        assertEquals(0, missed)
    }

    @Test
    fun aWrongPinSaysHowManyTriesAreLeft() {
        start(FakeHub(passkeys = 1))
        stage(SignInStage.EnterPin)
        type("0000")
        val ui = runBlocking { withTimeout(5_000) { vm.ui.first { it.message != null } } }
        assertEquals("Wrong PIN. 9 tries left.", ui.message)
        assertEquals(0, ui.typed)
        type("4711")
        stage(SignInStage.Done)
    }
}
