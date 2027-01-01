package app.hushpod.scanner

import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationWait
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.matcher.ProfanityLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StationReadyTest {

    private fun waits(station: StationModel, appWaits: Boolean) =
        StationAudioProfile.fromStation(station).waitsForFiltering(appWaits)

    @Test
    fun `a station follows the app until it has a choice of its own`() {
        val same = StationModel(id = "s", name = "S")
        assertEquals(StationWait.SAME_AS_APP, same.wait)
        assertTrue(waits(same, appWaits = true))
        assertFalse(waits(same, appWaits = false))

        val wait = same.copy(holdUntilClean = true)
        assertTrue(waits(wait, appWaits = false))

        val play = same.copy(playUnfiltered = true)
        assertEquals(StationWait.PLAY, play.wait)
        assertFalse(waits(play, appWaits = true))
    }

    @Test
    fun `a station of originals never waits`() {
        val original = StationModel(
            id = "s", name = "S", holdUntilClean = true,
            filterLevel = ProfanityLevel.OFF.name, filterExplicit = false, filterReligious = false,
            adPolicy = AdPolicyMode.OFF.name
        )
        assertFalse(waits(original, appWaits = true))
    }

    @Test
    fun `off, next episode and hours are three different things`() {
        val station = StationModel(id = "s", name = "S")
        assertEquals(3, station.keepOfflineCount)
        assertTrue(station.getsNextReady)
        assertTrue(station.copy(keepOfflineCount = StationModel.NEXT_EPISODE).getsNextReady)
        assertFalse(station.copy(keepOfflineCount = null).getsNextReady)
    }

    @Test
    fun `playing anyway travels with a shared station, and older links follow the app`() {
        val payload = HushStationSharePayload(name = "Shared", audioProfile = HushStationAudioDto(playUnfiltered = true))
        val decoded = StationPortabilityManager.decodePayload(
            StationPortabilityManager.WEB_SHARE_PREFIX + StationPortabilityManager.encodeUrlFragment(payload)
        )!!
        assertEquals(StationWait.PLAY, StationPortabilityManager.toStationEntities(decoded, emptyList(), 0).first.wait)

        val old = StationPortabilityManager.decodePayload("""{"name":"Old","audio_profile":{"hold_until_clean":true}}""")!!
        assertEquals(StationWait.WAIT, StationPortabilityManager.toStationEntities(old, emptyList(), 0).first.wait)
        val older = StationPortabilityManager.decodePayload("""{"name":"Older"}""")!!
        assertEquals(StationWait.SAME_AS_APP, StationPortabilityManager.toStationEntities(older, emptyList(), 0).first.wait)
    }

    @Test
    fun `what plays on a station belongs to it, unless the listener or Up Next had it first`() {
        val station = DownloadStarter.stationOr("s", DownloadStarter.QUEUE)
        assertEquals("s", DownloadStarter.stationId(station))
        assertNull(DownloadStarter.stationId(DownloadStarter.stationOr(null, DownloadStarter.QUEUE)))
        assertEquals(station, DownloadStarter.owner(null, station))
        assertEquals(DownloadStarter.YOU, DownloadStarter.owner(DownloadStarter.YOU, station))
        assertEquals(DownloadStarter.QUEUE, DownloadStarter.owner(DownloadStarter.QUEUE, station))
    }
}
