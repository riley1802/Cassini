package dev.riley.jarvis.ui.signin

import dev.riley.jarvis.data.hub.HubIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class SignInTextTest {
    private fun fail(reason: String, tries: Int? = null, until: String? = null) =
        HubIn.AuthFail("auth.pin", reason, tries, until, null)

    @Test
    fun wrongPinCountsDown() {
        assertEquals("Wrong PIN. 4 tries left.", SignInViewModel.failText(fail("wrong_pin", 4)))
        assertEquals("Wrong PIN. 1 try left before it locks for 15 minutes.", SignInViewModel.failText(fail("wrong_pin", 1)))
    }

    @Test
    fun lockShowsLocalTime() {
        val text = SignInViewModel.failText(fail("locked", 0, "2026-12-03T21:15:00+00:00"), ZoneId.of("America/Chicago"))
        assertEquals("Too many wrong tries. Locked until 3:15 PM.", text)
    }

    @Test
    fun expiredResumeSaysNothing() = assertNull(SignInViewModel.failText(fail("resume_expired")))
}
