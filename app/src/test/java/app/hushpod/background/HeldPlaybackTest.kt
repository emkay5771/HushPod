package app.hushpod.background

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldPlaybackTest {
    private val moment = 60_000L
    private val hours = 6 * 60 * 60_000L

    @Test
    fun goesOnSoonAfterStopping() {
        assertTrue(playsOnAfterWaiting(moment, isFolderFile = false, wasPlaying = true))
        assertTrue(playsOnAfterWaiting(moment, isFolderFile = true, wasPlaying = true))
        assertTrue(playsOnAfterWaiting(moment, isFolderFile = true, wasPlaying = false))
    }

    @Test
    fun staysQuietWhenTheChargerCameHoursLater() {
        assertFalse(playsOnAfterWaiting(hours, isFolderFile = false, wasPlaying = true))
        assertFalse(playsOnAfterWaiting(hours, isFolderFile = true, wasPlaying = true))
        assertFalse(playsOnAfterWaiting(hours, isFolderFile = true, wasPlaying = false))
    }

    @Test
    fun aPodcastSomeonePressedPlayOnStartsWhenItsReady() {
        assertTrue(playsOnAfterWaiting(hours, isFolderFile = false, wasPlaying = false))
    }
}
