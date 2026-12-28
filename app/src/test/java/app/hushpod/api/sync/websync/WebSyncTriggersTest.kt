package app.hushpod.api.sync.websync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WebSyncTriggersTest {
    @Test
    fun manyChangesBecomeOneSync_andSteadyChangesStillSyncInTime() = runTest {
        val changes = MutableSharedFlow<Unit>()
        val syncedAt = ArrayList<Long>()
        val job = launch {
            changes.onceSettled(quietMs = 10_000, atMostMs = 60_000, clock = { currentTime }) { syncedAt += currentTime }
        }
        delay(1)
        repeat(5) { changes.emit(Unit); delay(1_000) }
        delay(100_000)
        assertEquals(listOf(14_001L), syncedAt)

        syncedAt.clear()
        val start = currentTime
        repeat(40) { changes.emit(Unit); delay(5_000) } // never quiet for 10 seconds
        assertEquals(listOf(60_000L, 120_000L, 180_000L), syncedAt.map { it - start })
        job.cancel()
    }
}
