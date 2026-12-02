package dev.riley.jarvis.ui.settings

import androidx.lifecycle.ViewModel
import dev.riley.jarvis.data.FlintTool
import dev.riley.jarvis.data.JarvisSettings
import dev.riley.jarvis.data.SettingsRepository
import dev.riley.jarvis.data.SpeechSpeed
import kotlinx.coroutines.flow.StateFlow

class SettingsViewModel(private val repo: SettingsRepository) : ViewModel() {
    val settings: StateFlow<JarvisSettings> = repo.settings

    fun setNotifications(on: Boolean) = repo.update { it.copy(notificationsOn = on) }
    fun setBadges(on: Boolean) = repo.update { it.copy(badgesOn = on) }
    fun setReadAloud(on: Boolean) = repo.update { it.copy(readRepliesAloud = on) }
    fun setShareLocation(on: Boolean) = repo.update { it.copy(shareLocation = on) }
    fun setTool(tool: FlintTool, on: Boolean) = repo.update { it.copy(tools = it.tools + (tool to on)) }

    /** Tapping Speed steps Slow, Normal, Fast and wraps around. */
    fun cycleSpeed() = repo.update {
        val all = SpeechSpeed.entries
        it.copy(speed = all[(it.speed.ordinal + 1) % all.size])
    }
}
