package app.hushpod.api.sync.websync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryKeyReminderTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 100 * day

    @Test
    fun laterIsRespectedForThreeDays() {
        assertTrue(mayRemindAboutRecoveryKey(laterAtMs = 0, nowMs = now))
        assertFalse(mayRemindAboutRecoveryKey(laterAtMs = now, nowMs = now))
        assertFalse(mayRemindAboutRecoveryKey(laterAtMs = now - 3 * day + 1, nowMs = now))
        assertTrue(mayRemindAboutRecoveryKey(laterAtMs = now - 3 * day, nowMs = now))
    }

    @Test
    fun aChangedClockCannotSilenceTheReminder() {
        assertTrue(mayRemindAboutRecoveryKey(laterAtMs = now + day, nowMs = now))
    }
}
