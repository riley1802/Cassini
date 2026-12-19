package dev.riley.jarvis.ui.settings

import dev.riley.jarvis.R
import androidx.compose.ui.res.stringResource
import dev.riley.jarvis.ui.theme.metal
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import dev.riley.jarvis.data.FlintTool
import dev.riley.jarvis.data.JarvisSettings
import dev.riley.jarvis.data.voice.SpeechModel
import dev.riley.jarvis.data.voice.SpeechModelStatus
import dev.riley.jarvis.ui.components.Avatar
import dev.riley.jarvis.ui.components.Group
import dev.riley.jarvis.ui.components.GroupRow
import dev.riley.jarvis.ui.components.RowTrailing
import dev.riley.jarvis.ui.components.SheetHeader
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme

/** Everything the settings body can change, so the screen stays a plain function of state. */
class SettingsActions(
    val onNotifications: (Boolean) -> Unit,
    val onBadges: (Boolean) -> Unit,
    val onReadAloud: (Boolean) -> Unit,
    val onShareLocation: (Boolean) -> Unit,
    val onCycleSpeed: () -> Unit,
    val onTool: (FlintTool, Boolean) -> Unit,
    val onSpeechModel: (SpeechModel) -> Unit,
)

/** Which speech model is picked, and where each one stands on this phone. */
data class SpeechPickerState(
    val selected: SpeechModel,
    val status: Map<SpeechModel, SpeechModelStatus>,
)

private fun speechLine(model: SpeechModel, status: SpeechModelStatus?): String {
    val size = "${model.parameters} parameters, ${model.sizeMb} MB"
    return when (status) {
        is SpeechModelStatus.Ready -> "$size. On this phone."
        is SpeechModelStatus.Downloading -> "$size. Downloading ${(status.fraction * 100).toInt()}%."
        is SpeechModelStatus.Failed -> "$size. Download failed: ${status.reason}. Tap to try again."
        is SpeechModelStatus.NeedsApproval -> "$size. Not on Wi-Fi: tap to download it over mobile data."
        else -> "$size. Downloads when you pick it."
    }
}

/** Body of the Settings sheet: grouped rounded cards, toggles on the right. */
@Composable
fun ColumnScope.SettingsSheetContent(
    settings: JarvisSettings,
    actions: SettingsActions,
    speech: SpeechPickerState,
    onDone: () -> Unit,
) {
    val c = JarvisTheme.colors
    SheetHeader(
        title = "Settings",
        trailing = {
            Text(
                "Done",
                style = JarvisTheme.type.bodyStrong,
                color = c.textPrimary,
                modifier = Modifier
                    .pressable(onClick = onDone)
                    .clip(JarvisShapes.chip)
                    .background(metal(c.steelTop, c.steelBottom))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("settingsDone"),
            )
        },
    )
    Column(
        Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
            .padding(bottom = 32.dp)
            .testTag("settingsBody"),
    ) {
        Group("Account") {
            GroupRow(
                settings.accountName,
                leading = { Avatar(settings.accountName) },
                trailing = RowTrailing.None,
                isLast = true,
            ) 
        }
        Group("Devices") {
            GroupRow(
                "Connections",
                icon = JarvisIcons.Layers,
                trailing = RowTrailing.Value("${settings.devicesConnected} connected", chevron = false),
            )
        }
        Group("Notifications") {
            GroupRow(
                "Get notified",
                icon = JarvisIcons.Bell,
                subtitle = "${stringResource(R.string.app_name)} can notify you when a reply or a task needs you.",
                trailing = RowTrailing.Toggle(settings.notificationsOn, actions.onNotifications),
                isLast = false,
                modifier = Modifier.testTag("rowNotifications"),
            )
            GroupRow(
                "Badges",
                icon = JarvisIcons.Phone,
                trailing = RowTrailing.Toggle(settings.badgesOn, actions.onBadges),
                isFirst = false,
                isLast = false,
                modifier = Modifier.testTag("rowBadges"),
            )
            GroupRow(
                "Quiet hours",
                icon = JarvisIcons.Moon,
                trailing = RowTrailing.Value(settings.quietHours, chevron = false),
                isFirst = false,
            )
        }
        Group("Speech recognition") {
            val models = SpeechModel.entries
            models.forEachIndexed { i, model ->
                GroupRow(
                    model.label,
                    icon = JarvisIcons.Waveform,
                    subtitle = speechLine(model, speech.status[model]),
                    trailing = if (model == speech.selected) RowTrailing.Value("In use", chevron = false) else RowTrailing.None,
                    isFirst = i == 0,
                    isLast = i == models.lastIndex,
                    onClick = { actions.onSpeechModel(model) },
                    modifier = Modifier.testTag("rowSpeech:${model.name}"),
                )
            }
        }
        Group("Voice") {
            GroupRow(
                "Voice",
                icon = JarvisIcons.Speaker,
                trailing = RowTrailing.Value(settings.voice, chevron = false),
                isLast = false,
            )
            GroupRow(
                "Speed",
                icon = JarvisIcons.FastForward,
                trailing = RowTrailing.Value(settings.speed.label, chevron = false),
                isFirst = false,
                isLast = false,
                onClick = actions.onCycleSpeed,
                modifier = Modifier.testTag("rowSpeed"),
            )
            GroupRow(
                "Language",
                icon = JarvisIcons.Globe,
                trailing = RowTrailing.Value(settings.speechLanguage, chevron = false),
                isFirst = false,
                isLast = false,
            )
            GroupRow(
                "Read replies aloud",
                icon = JarvisIcons.Waveform,
                trailing = RowTrailing.Toggle(settings.readRepliesAloud, actions.onReadAloud),
                isFirst = false,
            )
        }
        Group("Flint's tools") {
            val tools = FlintTool.entries
            tools.forEachIndexed { i, tool ->
                GroupRow(
                    tool.label,
                    icon = tool.icon,
                    subtitle = tool.description,
                    trailing = RowTrailing.Toggle(settings.isToolOn(tool)) { actions.onTool(tool, it) },
                    isFirst = i == 0,
                    isLast = i == tools.lastIndex,
                    modifier = Modifier.testTag("rowTool:${tool.name}"),
                )
            }
        }
        Group("Privacy") {
            GroupRow(
                "Share location",
                icon = JarvisIcons.Location,
                subtitle = "Lets Jarvis answer questions about what's nearby.",
                trailing = RowTrailing.Toggle(settings.shareLocation, actions.onShareLocation),
            )
        }
        Group(null, Modifier.padding(top = 18.dp)) {
            GroupRow(
                "Sign out",
                leading = { Icon(JarvisIcons.SignOut, null, tint = c.danger) },
                trailing = RowTrailing.None,
            )
        }
    }
}

private val FlintTool.icon: ImageVector
    get() = when (this) {
        FlintTool.WebSearch -> JarvisIcons.Search
        FlintTool.FilesAndNotes -> JarvisIcons.Doc
        FlintTool.HomelabControl -> JarvisIcons.Laptop
        FlintTool.Email -> JarvisIcons.Mail
    }
