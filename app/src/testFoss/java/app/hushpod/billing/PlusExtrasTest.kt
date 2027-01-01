package app.hushpod.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlusExtrasTest {
    @Test
    fun `the GitHub version locks the extras, and points to Google Play while it has no plans`() {
        assertTrue(HushCastCloudFeature.locksExtras)
        assertEquals(!HushCastCloudFeature.enabled, HushCastCloudFeature.plusOnlyOnPlay)
    }
}
