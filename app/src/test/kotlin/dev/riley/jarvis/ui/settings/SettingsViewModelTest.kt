package dev.riley.jarvis.ui.settings

import dev.riley.jarvis.data.FakeSettingsRepository
import dev.riley.jarvis.data.FlintTool
import dev.riley.jarvis.data.SpeechSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsViewModelTest {
    private val vm = SettingsViewModel(FakeSettingsRepository())

    @Test fun `toggles change only their own setting`() {
        val before = vm.settings.value
        vm.setBadges(!before.badgesOn)
        assertEquals(before.copy(badgesOn = !before.badgesOn), vm.settings.value)
        vm.setNotifications(false)
        assertFalse(vm.settings.value.notificationsOn)
        vm.setShareLocation(true)
        assertTrue(vm.settings.value.shareLocation)
        vm.setReadAloud(true)
        assertTrue(vm.settings.value.readRepliesAloud)
    }

    @Test fun `each Flint tool switches on its own`() {
        assertTrue(FlintTool.entries.all { vm.settings.value.isToolOn(it) })
        vm.setTool(FlintTool.Email, false)
        assertFalse(vm.settings.value.isToolOn(FlintTool.Email))
        assertTrue((FlintTool.entries - FlintTool.Email).all { vm.settings.value.isToolOn(it) })
        vm.setTool(FlintTool.Email, true)
        assertTrue(vm.settings.value.isToolOn(FlintTool.Email))
    }

    @Test fun `speed cycles slow normal fast and wraps`() {
        val seen = (1..SpeechSpeed.entries.size).map { vm.cycleSpeed(); vm.settings.value.speed }
        assertEquals(SpeechSpeed.entries.toSet(), seen.toSet())
        assertEquals(seen.first(), (vm.cycleSpeed().let { vm.settings.value.speed }))
    }
}
