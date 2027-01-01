package app.hushpod.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlusExtrasTest {
    @Test
    fun `the Play version only locks what it sells, and never points to another version`() {
        assertEquals(HushCastCloudFeature.enabled, HushCastCloudFeature.locksExtras)
        assertFalse(HushCastCloudFeature.plusOnlyOnPlay)
    }
}
