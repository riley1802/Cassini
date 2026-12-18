package dev.riley.jarvis.ui.health

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.RecentMeds
import dev.riley.jarvis.ui.components.JarvisIconButton
import dev.riley.jarvis.ui.components.SheetHeader
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme
import dev.riley.jarvis.ui.theme.icons.HealthIcons
import dev.riley.jarvis.ui.theme.metal

/**
 * The Med button's sheet: the meds he took lately (tap one to log it again) and a field for a
 * new one. There is no schedule and no reminder: this only logs what he took, when he took it.
 */
@Composable
fun MedSheetContent(recent: List<String>, onLog: (String) -> Unit, onClose: () -> Unit) {
    val c = JarvisTheme.colors
    var typed by rememberSaveable { mutableStateOf("") }
    val clean = RecentMeds.clean(typed)
    val submit = { clean?.let(onLog) ?: Unit }

    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("medSheetContent")) {
        SheetHeader(
            "Log a medication",
            leading = { JarvisIconButton(JarvisIcons.Close, "Close", onClick = onClose) },
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (recent.isEmpty()) {
                Text(
                    "Nothing logged lately. Type what you took below.",
                    style = JarvisTheme.type.caption,
                    color = c.textSecondary,
                    modifier = Modifier.padding(bottom = 12.dp).testTag("medNoRecent"),
                )
            } else {
                Text("RECENT", style = JarvisTheme.type.caption, color = c.textTertiary, modifier = Modifier.padding(bottom = 6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                    recent.forEach { med ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(JarvisShapes.card)
                                .background(metal(c.panelTop, c.panelBottom))
                                .border(1.dp, c.outline, JarvisShapes.card)
                                .pressable(onClick = { onLog(med) })
                                .padding(horizontal = 12.dp, vertical = 11.dp)
                                .testTag("recentMed:$med"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(HealthIcons.Pill, null, tint = c.health, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(med, style = JarvisTheme.type.bodyStrong, color = c.textPrimary, modifier = Modifier.weight(1f), maxLines = 1)
                            Text("Log again", style = JarvisTheme.type.caption, color = c.textSecondary)
                        }
                    }
                }
            }

            Text("NEW", style = JarvisTheme.type.caption, color = c.textTertiary, modifier = Modifier.padding(bottom = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(JarvisShapes.field)
                        .background(metal(c.panelTop, c.panelBottom))
                        .border(1.dp, c.outlineStrong, JarvisShapes.field)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (typed.isEmpty()) {
                        Text("e.g. 2 ibuprofen", style = JarvisTheme.type.body, color = c.textTertiary)
                    }
                    BasicTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        singleLine = true,
                        textStyle = JarvisTheme.type.body.copy(color = c.textPrimary),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        modifier = Modifier.fillMaxWidth().testTag("medField"),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(if (clean != null) metal(c.chromeTop, c.chromeBottom) else metal(c.steelTop, c.steelBottom))
                        .pressable(onClick = { submit() }, enabled = clean != null)
                        .padding(horizontal = 18.dp)
                        .testTag("medLog"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Log", style = JarvisTheme.type.bodyStrong, color = if (clean != null) c.onChrome else c.textTertiary)
                }
            }
        }
    }
}
