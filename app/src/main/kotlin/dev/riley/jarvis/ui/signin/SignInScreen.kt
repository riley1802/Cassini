package dev.riley.jarvis.ui.signin

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.hub.Passkeys
import dev.riley.jarvis.ui.components.LogoMark
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.theme.metal

/** Everything the screen needs to call back into, so it can be drawn in tests without a hub. */
class SignInActions(
    val onDigit: (Char) -> Unit,
    val onBackspace: () -> Unit,
    val onPasskey: () -> Unit,
    val onAddPasskey: () -> Unit,
    val onSkipPasskey: () -> Unit,
    val onRetry: () -> Unit,
)

@Composable
fun SignInScreen(vm: SignInViewModel, passkeys: Passkeys, deviceName: String, ui: SignInUi) {
    LaunchedEffect(ui.stage, ui.passkeyReady) { vm.autoPrompt(passkeys) }
    SignInContent(
        ui,
        SignInActions(
            onDigit = vm::onDigit,
            onBackspace = vm::onBackspace,
            onPasskey = { vm.usePasskey(passkeys) },
            onAddPasskey = { vm.addPasskey(passkeys, deviceName) },
            onSkipPasskey = vm::skipPasskey,
            onRetry = vm::retry,
        ),
    )
}

/**
 * The sign-in screen: the mark, one heading for where things stand, and below it the PIN pad,
 * the passkey offer, or the "can't reach the hub" note.
 */
@Composable
fun SignInContent(ui: SignInUi, actions: SignInActions) {
    val c = JarvisTheme.colors
    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .testTag("signIn"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(0.6f))
        LogoMark(size = 52.dp)
        Spacer(Modifier.height(18.dp))
        AnimatedContent(
            targetState = ui.stage,
            transitionSpec = { fadeIn(JarvisMotion.fadeIn()) togetherWith fadeOut(JarvisMotion.fadeOut()) },
            label = "signInStage",
        ) { stage ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(heading(stage), style = JarvisTheme.type.screenTitle, color = c.textPrimary, textAlign = TextAlign.Center)
                val sub = subline(stage)
                if (sub != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        sub, style = JarvisTheme.type.body, color = c.textSecondary, textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 320.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        when (ui.stage) {
            SignInStage.CreatePin, SignInStage.ConfirmPin, SignInStage.EnterPin -> {
                Dots(ui.typed)
                MessageLine(ui.message)
                Spacer(Modifier.weight(0.4f))
                Keypad(
                    enabled = !ui.busy,
                    showPasskey = ui.stage == SignInStage.EnterPin && ui.passkeyReady,
                    actions = actions,
                )
            }
            SignInStage.AddPasskey -> {
                MessageLine(ui.message)
                Spacer(Modifier.weight(0.4f))
                WideButton("Add passkey", primary = true, enabled = !ui.busy, onClick = actions.onAddPasskey, tag = "addPasskey")
                Spacer(Modifier.height(10.dp))
                WideButton("Not now", primary = false, enabled = !ui.busy, onClick = actions.onSkipPasskey, tag = "skipPasskey")
            }
            SignInStage.Unreachable -> {
                if (ui.linkReason != null) {
                    Text(ui.linkReason, style = JarvisTheme.type.caption, color = c.textTertiary, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.weight(0.4f))
                WideButton("Try again", primary = true, enabled = true, onClick = actions.onRetry, tag = "retry")
            }
            SignInStage.Connecting, SignInStage.Done -> Spacer(Modifier.weight(0.4f))
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun heading(stage: SignInStage) = when (stage) {
    SignInStage.Connecting -> "Connecting to the hub"
    SignInStage.Unreachable -> "Can't reach the hub"
    SignInStage.CreatePin -> "Set a 4-digit PIN"
    SignInStage.ConfirmPin -> "Type it again"
    SignInStage.EnterPin -> "Enter your PIN"
    SignInStage.AddPasskey -> "Use your fingerprint next time?"
    SignInStage.Done -> ""
}

private fun subline(stage: SignInStage) = when (stage) {
    SignInStage.Unreachable -> "The hub is on the desktop, over Tailscale. Check that Tailscale is on here and the desktop is up."
    SignInStage.CreatePin -> "You'll use it to sign in to Cassini."
    SignInStage.AddPasskey -> "This adds a passkey for this phone, so a fingerprint signs you in."
    else -> null
}

@Composable
private fun Dots(typed: Int) {
    val c = JarvisTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.testTag("pinDots")) {
        repeat(4) { i ->
            val on = i < typed
            val scale by animateFloatAsState(if (on) 1f else 0.8f, JarvisMotion.press(), label = "dot")
            Box(
                Modifier
                    .size(14.dp)
                    .scale(scale)
                    .clip(CircleShape)
                    .then(if (on) Modifier.background(c.accent) else Modifier.border(1.5.dp, c.outlineStrong, CircleShape)),
            )
        }
    }
}

@Composable
private fun MessageLine(message: String?) {
    Box(Modifier.height(44.dp).padding(top = 14.dp), contentAlignment = Alignment.TopCenter) {
        if (message != null) {
            Text(
                message, style = JarvisTheme.type.caption, color = JarvisTheme.colors.danger, textAlign = TextAlign.Center,
                modifier = Modifier.testTag("signInMessage"),
            )
        }
    }
}

@Composable
private fun Keypad(enabled: Boolean, showPasskey: Boolean, actions: SignInActions) {
    val rows = listOf("123", "456", "789")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { d -> Key(enabled, "key:$d", { actions.onDigit(d) }) { KeyText(d) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (showPasskey) {
                Key(enabled, "key:passkey", actions.onPasskey) {
                    Icon(JarvisIcons.Fingerprint, "Use passkey", tint = JarvisTheme.colors.textPrimary, modifier = Modifier.size(26.dp))
                }
            } else {
                Spacer(Modifier.size(KeySize))
            }
            Key(enabled, "key:0", { actions.onDigit('0') }) { KeyText('0') }
            Key(enabled, "key:back", actions.onBackspace, plain = true) {
                Icon(JarvisIcons.Backspace, "Delete", tint = JarvisTheme.colors.textSecondary, modifier = Modifier.size(24.dp))
            }
        }
    }
}

private val KeySize = 72.dp

@Composable
private fun Key(enabled: Boolean, tag: String, onClick: () -> Unit, plain: Boolean = false, content: @Composable () -> Unit) {
    val c = JarvisTheme.colors
    val shape = JarvisShapes.button
    Box(
        Modifier
            .size(KeySize)
            .pressable(onClick = onClick, enabled = enabled)
            .clip(shape)
            .then(if (plain) Modifier else Modifier.background(metal(c.steelTop, c.steelBottom)).border(1.dp, c.outline, shape))
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun KeyText(d: Char) = Text(d.toString(), style = JarvisTheme.type.screenTitle, color = JarvisTheme.colors.textPrimary)

@Composable
private fun WideButton(label: String, primary: Boolean, enabled: Boolean, onClick: () -> Unit, tag: String) {
    val c = JarvisTheme.colors
    val shape = JarvisShapes.button
    Box(
        Modifier
            .fillMaxWidth()
            .widthIn(max = 360.dp)
            .height(52.dp)
            .pressable(onClick = onClick, enabled = enabled, pressedScale = 0.98f)
            .clip(shape)
            .background(if (primary) metal(c.chromeTop, c.chromeBottom) else metal(c.steelTop, c.steelBottom), alpha = if (enabled) 1f else 0.5f)
            .then(if (primary) Modifier else Modifier.border(1.dp, c.outlineStrong, shape))
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = JarvisTheme.type.bodyStrong, color = if (primary) c.onChrome else c.textPrimary)
    }
}
