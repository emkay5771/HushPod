package app.hushpod.api.sync.websync

import app.hushpod.api.sync.websync.WebSyncEngine.Outcome
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/** Item 24: the phone saves what it downloads, sends what changed, and loses nothing when stopped halfway. */
class WebSyncEngineTest {
    @get:Rule val folder = TemporaryFolder()

    private val key = ByteArray(32) { it.toByte() }
    private val hmac = WebSyncCrypto.deriveRecordHmacKey(key)
    private val server = FakeServer()
    private var now = 1_800_000_000_000L

    /** A phone with its own library and saved state. Each sync loads the state again, as a new process would. */
    private inner class Phone(name: String) {
        val library = FakeLibrary()
        val store = WebSyncStateStore(folder.root.resolve("$name.json"))
        fun state() = store.load(WebSyncEngine.accountTag(key))
        suspend fun sync(): Outcome = WebSyncEngine(server, library, store, state(), key) { now }.sync().also { now += 60_000 }
    }

    private suspend fun browserPush(type: String, rawKey: String, json: String, deleted: Boolean = false, clientTs: Long = now) {
        server.push(
            now,
            JSONArray().put(
                JSONObject().put("recordType", type).put("recordKeyHash", WebSyncCrypto.hmacKeyHash(hmac, rawKey))
                    .put("clientTs", clientTs).put("payload", WebSyncCrypto.compressAndEncrypt(key, json)).put("deleted", deleted),
            ),
        )
    }

    private suspend fun browserFollow(feed: String) =
        browserPush("subscription", feed, JSONObject().put("feedUrl", feed).put("title", "Web title").put("_rk", feed).toString())

    private suspend fun browserUnfollow(feed: String) =
        browserPush("subscription", feed, JSONObject().put("feedUrl", feed).put("_rk", feed).toString(), deleted = true)

    private fun serverRecord(type: String, rawKey: String): JSONObject? =
        server.rows["$type|${WebSyncCrypto.hmacKeyHash(hmac, rawKey)}"]?.takeIf { !it.deleted }
            ?.let { JSONObject(WebSyncCrypto.decryptAndDecompress(key, it.payload)) }

    private fun serverQueue(): List<String> = server.queuePayload
        ?.let { JSONObject(WebSyncCrypto.decryptAndDecompress(key, it)).getJSONArray("items").objects() }
        ?.map { SyncQueueItem.parse(it)!!.key }.orEmpty()

    private fun serverPlayback(): JSONObject = JSONObject(WebSyncCrypto.decryptAndDecompress(key, server.queuePayload!!))

    private fun serverCurrent(): String? = serverPlayback().optJSONObject("current")?.let { SyncQueueItem.parse(it)?.key }

    /** What the browser saves when it starts an episode, or with a null [current] when it finishes one. */
    private suspend fun browserPlays(current: String?, atMs: Long?, items: List<String> = emptyList()) {
        val json = JSONObject().put("items", JSONArray(items.map { JSONObject(FakeLibrary.item(it).json) }))
            .put("current", current?.let { JSONObject(FakeLibrary.item(it).json) } ?: JSONObject.NULL)
        if (atMs != null) json.put("currentAt", atMs)
        server.postQueue(server.queueRevision, WebSyncCrypto.compressAndEncrypt(key, json.toString()))
    }

    private suspend fun browserQueue(keys: List<String>) {
        val json = JSONObject().put("items", JSONArray(keys.map { JSONObject(FakeLibrary.item(it).json) })).toString()
        server.postQueue(server.queueRevision, WebSyncCrypto.compressAndEncrypt(key, json))
    }

    @Test
    fun aShowFollowedOnThePhoneReachesTheServerAndOneFollowedInTheBrowserReachesThePhone() = runTest {
        val phone = Phone("a")
        phone.library.shows["https://phone.example/feed"] = "Phone show"
        browserFollow("https://web.example/feed")

        assertEquals(Outcome.OK, phone.sync())

        assertEquals("Phone show", serverRecord("subscription", "https://phone.example/feed")?.getString("title"))
        assertEquals("https://phone.example/feed", serverRecord("subscription", "https://phone.example/feed")?.getString("_rk"))
        assertTrue("https://web.example/feed" in phone.library.shows)
    }

    @Test
    fun nothingIsSentAgainWhenNothingChanged() = runTest {
        val phone = Phone("a")
        phone.library.shows["https://a.example/feed"] = "A"
        phone.library.progress["https://a.example/feed\n1"] = FakeLibrary.Progress(12, false, now / 1000)
        phone.library.upNext = listOf("https://a.example/feed\n2")
        browserFollow("https://web.example/feed")
        browserPush("playback", "https://a.example/feed\n9", FakeLibrary.playback("https://a.example/feed", "9", 12_345, false, now))
        phone.sync()
        val (pushes, revision) = server.pushes to server.queueRevision

        repeat(3) { assertEquals(Outcome.OK, phone.sync()) }

        assertEquals("the web's own title and exact milliseconds don't bounce back", pushes, server.pushes)
        assertEquals(revision, server.queueRevision)
    }

    @Test
    fun unfollowingWorksBothWays() = runTest {
        val phone = Phone("a")
        phone.library.shows += mapOf("https://a.example/feed" to "A", "https://b.example/feed" to "B")
        phone.sync()
        phone.library.shows.remove("https://a.example/feed")
        browserUnfollow("https://b.example/feed")

        phone.sync()
        phone.sync()

        assertEquals(null, serverRecord("subscription", "https://a.example/feed"))
        assertTrue(phone.library.shows.isEmpty())
    }

    @Test
    fun foldersMadeChangedAndDeletedOnEitherSideReachTheOther() = runTest {
        val phone = Phone("a")
        phone.library.folders["f1"] = "Morning" to listOf("https://a.example/feed")
        browserPush("folder", "f2", FakeLibrary.folder("f2", "Night", listOf("https://b.example/feed")))
        phone.sync()
        assertEquals("Morning", serverRecord("folder", "f1")?.getString("name"))
        assertEquals("Night" to listOf("https://b.example/feed"), phone.library.folders["f2"])

        browserPush("folder", "f1", FakeLibrary.folder("f1", "Commute", listOf("https://a.example/feed", "https://c.example/feed")))
        phone.sync()
        assertEquals("Commute" to listOf("https://a.example/feed", "https://c.example/feed"), phone.library.folders["f1"])

        phone.library.folders.remove("f2")
        browserPush("folder", "f1", FakeLibrary.folder("f1", "Commute", emptyList()), deleted = true)
        phone.sync()
        assertEquals(null, serverRecord("folder", "f2"))
        assertFalse("f1" in phone.library.folders)

        val seq = server.seq
        phone.sync()
        assertEquals("nothing is sent again", seq, server.seq)
    }

    @Test
    fun aFolderChangedOnBothSidesKeepsThePhonesVersion() = runTest {
        val phone = Phone("a")
        phone.library.folders["f1"] = "Morning" to emptyList()
        phone.sync()
        browserPush("folder", "f1", FakeLibrary.folder("f1", "Web name", emptyList()))
        phone.library.folders["f1"] = "Phone name" to emptyList()
        phone.sync()
        assertEquals("Phone name", phone.library.folders["f1"]?.first)
        assertEquals("Phone name", serverRecord("folder", "f1")?.getString("name"))
    }

    @Test
    fun stationsFollowThePhoneAndNothingElse() = runTest {
        val phone = Phone("a")
        phone.library.stations["s1"] = "Commute"
        browserPush("station", "old", JSONObject().put("id", "old").put("_rk", "old").toString())
        phone.sync()
        phone.sync()
        assertEquals("Commute", serverRecord("station", "s1")?.getString("name"))
        assertEquals("a station the phone doesn't have goes away", null, serverRecord("station", "old"))

        phone.library.stations.remove("s1")
        phone.sync()
        assertEquals(null, serverRecord("station", "s1"))
    }

    @Test
    fun followingAgainAfterTheOtherSideUnfollowedSticks() = runTest {
        val phone = Phone("a")
        phone.library.shows["https://a.example/feed"] = "A"
        phone.sync()
        browserUnfollow("https://a.example/feed")
        phone.sync()
        assertTrue(phone.library.shows.isEmpty())

        phone.library.shows["https://a.example/feed"] = "A"
        phone.sync()
        phone.sync()

        assertEquals("A", serverRecord("subscription", "https://a.example/feed")?.getString("title"))
        assertTrue("https://a.example/feed" in phone.library.shows)
    }

    @Test
    fun aNewTitleHereDoesNotUndoAnUnfollowInTheBrowser() = runTest {
        val phone = Phone("a")
        phone.library.shows["https://a.example/feed"] = "A"
        phone.sync()
        phone.library.shows["https://a.example/feed"] = "A, renamed by its feed"
        browserUnfollow("https://a.example/feed")
        phone.sync()
        assertTrue(phone.library.shows.isEmpty())
        assertEquals(null, serverRecord("subscription", "https://a.example/feed"))
    }

    @Test
    fun theNewestListeningPositionWinsOnBothSides() = runTest {
        val phone = Phone("a")
        val episode = "https://a.example/feed\n1"
        phone.library.progress[episode] = FakeLibrary.Progress(100, false, now / 1000)
        phone.sync()

        browserPush("playback", episode, FakeLibrary.playback("https://a.example/feed", "1", 300_000, false, now))
        phone.sync()
        assertEquals(300, phone.library.progress[episode]?.positionSec)

        // The browser's position is older than what was heard on the phone since.
        browserPush("playback", episode, FakeLibrary.playback("https://a.example/feed", "1", 310_000, false, now))
        phone.library.progress[episode] = FakeLibrary.Progress(900, false, now / 1000 + 30)
        now += 40_000
        phone.sync()
        assertEquals(900, phone.library.progress[episode]?.positionSec)
        assertEquals(900_000L, serverRecord("playback", episode)?.getLong("positionMs"))
    }

    @Test
    fun oldProgressLeavingThePhonesListIsNotDeletedElsewhere() = runTest {
        val phone = Phone("a")
        val episode = "https://a.example/feed\n1"
        phone.library.progress[episode] = FakeLibrary.Progress(100, false, now / 1000)
        phone.library.scans["f".repeat(64)] = """{"file_sha256":"${"f".repeat(64)}","_rk":"${"f".repeat(64)}"}"""
        phone.sync()
        phone.library.progress.clear()
        phone.library.scans.clear()
        phone.sync()
        assertEquals(100_000L, serverRecord("playback", episode)?.getLong("positionMs"))
        assertTrue(serverRecord("segments", "f".repeat(64)) != null)
    }

    @Test
    fun aFeedThatDoesNotAnswerIsTriedAgainAndNothingAfterItIsHeldUp() = runTest {
        val phone = Phone("a")
        phone.library.downFeeds += "https://slow.example/feed"
        browserFollow("https://slow.example/feed")
        browserFollow("https://web.example/feed")

        phone.sync()
        assertEquals(listOf("https://web.example/feed"), phone.library.shows.keys.toList())
        assertEquals("the position moved on, the record is saved for later", 1, phone.state().inbox.size)

        phone.library.downFeeds.clear()
        phone.sync()
        assertFalse("waits before trying again", "https://slow.example/feed" in phone.library.shows)
        now += 16 * 60_000
        phone.sync()
        assertTrue("https://slow.example/feed" in phone.library.shows)
        assertTrue(phone.state().inbox.isEmpty())
    }

    @Test
    fun stoppingAtEveryPossiblePointLosesNothing() = runTest {
        // Calls in this scenario: 2 pulls, 1 push, read the queue, save the queue.
        for (stopAt in 1..5) for (replyLost in listOf(false, true)) {
            val server = FakeServer()
            val library = FakeLibrary().apply {
                shows["https://phone.example/feed"] = "Phone show"
                progress["https://phone.example/feed\n1"] = FakeLibrary.Progress(50, false, now / 1000)
                upNext = listOf("https://phone.example/feed\n1")
            }
            val rawFeeds = (1..5).map { "https://web$it.example/feed" }
            server.push(now, JSONArray(rawFeeds.map { feed ->
                JSONObject().put("recordType", "subscription").put("recordKeyHash", WebSyncCrypto.hmacKeyHash(hmac, feed))
                    .put("clientTs", now).put("deleted", false)
                    .put("payload", WebSyncCrypto.compressAndEncrypt(key, JSONObject().put("feedUrl", feed).put("_rk", feed).toString()))
            }))
            val webItem = JSONObject().put("items", JSONArray().put(JSONObject(FakeLibrary.item("https://web1.example/feed\n7").json)))
            server.postQueue(0, WebSyncCrypto.compressAndEncrypt(key, webItem.toString()))
            val setup = 2
            if (replyLost) server.failAfter = setup + stopAt else server.failBefore = setup + stopAt

            val store = WebSyncStateStore(folder.root.resolve("stop-$stopAt-$replyLost.json"))
            suspend fun run() = WebSyncEngine(server, library, store, store.load(WebSyncEngine.accountTag(key)), key) { now }.sync()
            runCatching { run() }.onFailure { assertTrue(it is IOException) }
            server.failBefore = null
            server.failAfter = null
            assertEquals(Outcome.OK, run())

            val where = "stopped at call $stopAt, reply lost: $replyLost"
            assertEquals(where, rawFeeds.toSet() + "https://phone.example/feed", library.shows.keys)
            assertEquals(where, listOf("https://phone.example/feed\n1", "https://web1.example/feed\n7"), library.upNext)
            val rows = server.rows.values.filter { !it.deleted }.map { WebSyncCrypto.decryptAndDecompress(key, it.payload) }
            assertEquals(where, 7, rows.size)
            val queue = JSONObject(WebSyncCrypto.decryptAndDecompress(key, server.queuePayload!!)).getJSONArray("items")
            assertEquals(where, 2, queue.length())
        }
    }

    @Test
    fun aClearedLibraryGetsItsShowsBackInsteadOfUnfollowingEverywhere() = runTest {
        val phone = Phone("a")
        (1..4).forEach { phone.library.shows["https://$it.example/feed"] = "$it" }
        phone.sync()
        phone.library.shows.clear()
        phone.sync()
        assertEquals(4, phone.library.shows.size)
        assertEquals(4, server.rows.values.count { it.type == "subscription" && !it.deleted })
    }

    @Test
    fun aDamagedStateFileOrAnotherKeyStartsOverWithoutLosingAnything() = runTest {
        val phone = Phone("a")
        phone.library.shows["https://a.example/feed"] = "A"
        phone.sync()
        folder.root.resolve("a.json").writeText("{\"version\":1,\"accou")
        browserFollow("https://web.example/feed")
        assertEquals(Outcome.OK, phone.sync())
        assertEquals(2, phone.library.shows.size)
        assertEquals(0, phone.store.load("another-tag").cursor)
    }

    @Test
    fun scansWaitWhenThePlanEndsAndAreSentWhenItComesBack() = runTest {
        val phone = Phone("a")
        val sha = "a".repeat(64)
        phone.library.scans[sha] = """{"file_sha256":"$sha","_rk":"$sha"}"""
        phone.library.shows["https://a.example/feed"] = "A"
        server.filteringAllowed = false
        assertEquals(Outcome.OK, phone.sync())
        assertTrue(serverRecord("subscription", "https://a.example/feed") != null)
        val pushes = server.pushes
        phone.sync()
        assertEquals("doesn't ask every time", pushes, server.pushes)

        server.filteringAllowed = true
        now += 7 * 3_600_000L
        phone.sync()
        assertTrue(serverRecord("segments", sha) != null)
    }

    @Test
    fun anAccountWithoutWebSyncIsLeftAlone() = runTest {
        val phone = Phone("a")
        phone.library.shows["https://a.example/feed"] = "A"
        server.allowed = false
        assertEquals(Outcome.NOT_ALLOWED, phone.sync())
        assertEquals(1, phone.library.shows.size)
    }

    // Up Next

    private val a = "https://f.example/feed\na"
    private val b = "https://f.example/feed\nb"
    private val c = "https://f.example/feed\nc"
    private val d = "https://f.example/feed\nd"

    @Test
    fun bothSidesEditUpNextAtOnceAndNoEditIsLost() = runTest {
        val phone = Phone("a")
        phone.library.upNext = listOf(a, b)
        phone.sync()
        phone.library.upNext = listOf(b, c) // played a, added c
        browserQueue(listOf(a, b, d)) // added d
        phone.sync()
        assertEquals(listOf(b, c, d), phone.library.upNext)
        assertEquals(listOf(b, c, d), serverQueue())
    }

    @Test
    fun anotherDeviceSavingInTheMiddleIsJoinedToo() = runTest {
        val phone = Phone("a")
        phone.library.upNext = listOf(a)
        phone.sync()
        phone.library.upNext = listOf(a, b)
        var once = true
        server.onGetQueue = {
            if (once) {
                once = false
                browserQueue(listOf(a, c))
            }
        }
        assertEquals(Outcome.OK, phone.sync())
        assertEquals(setOf(a, b, c), serverQueue().toSet())
        assertEquals(serverQueue(), phone.library.upNext)
    }

    @Test
    fun anEditOnThePhoneDuringTheMergeIsKept() = runTest {
        val phone = Phone("a")
        phone.library.upNext = listOf(a)
        phone.sync()
        browserQueue(listOf(a, b))
        phone.library.beforeReplace = { phone.library.upNext = listOf(a, c) }
        phone.sync()
        assertEquals(setOf(a, b, c), phone.library.upNext.toSet())
        assertEquals(phone.library.upNext, serverQueue())
    }

    @Test
    fun anEpisodeThePhoneCannotFindStaysInTheListForTheOthers() = runTest {
        val phone = Phone("a")
        val lost = "https://gone.example/feed\nx"
        phone.library.downFeeds += "https://gone.example/feed"
        phone.library.upNext = listOf(a, b)
        phone.sync()
        browserQueue(listOf(a, lost, b))
        phone.sync()
        assertEquals(listOf(a, b), phone.library.upNext)
        assertEquals(listOf(a, lost, b), serverQueue())

        phone.library.upNext = listOf(b)
        phone.sync()
        assertEquals("playing a doesn't remove the one that's missing", listOf(lost, b), serverQueue())

        phone.library.downFeeds.clear()
        now += 2 * 3_600_000L
        phone.sync()
        assertEquals(listOf(lost, b), phone.library.upNext)
    }

    @Test
    fun aListThePhoneCannotReadIsNeverReplaced() = runTest {
        val phone = Phone("a")
        phone.library.upNext = listOf(a)
        server.queueRevision = 5
        server.queuePayload = WebSyncCrypto.compressAndEncrypt(ByteArray(32) { 9 }, """{"items":[]}""")
        phone.sync()
        assertEquals(5, server.queueRevision)
    }

    @Test
    fun queueMergeRules() {
        fun merge(base: String, local: String, remote: String) =
            QueueMerge.merge(base.map { "$it" }, local.map { "$it" }, remote.map { "$it" }).joinToString("")
        assertEquals("AB", merge("", "AB", ""))
        assertEquals("first sync keeps both lists, the phone's first", "ABC", merge("", "AB", "C"))
        assertEquals("the browser reordered", "CAB", merge("ABC", "ABC", "CAB"))
        assertEquals("the phone reordered", "BAC", merge("ABC", "BAC", "ABC"))
        assertEquals("phone moves, browser adds after C", "CXBA", merge("ABC", "CBA", "ABCX"))
        assertEquals("removed on one side, moved on the other", "CA", merge("ABC", "AC", "CBA"))
        assertEquals("both cleared", "", merge("ABC", "", ""))
        assertEquals("both added the same one", "AX", merge("A", "AX", "AX"))
    }

    @Test
    fun syncQueueCarriesCurrentEpisodeAndPreservesRemoteWhenPhoneHasNone() = runTest {
        val phone = Phone("a")
        phone.library.upNext = listOf(b, c)
        phone.library.current = a
        assertEquals(Outcome.OK, phone.sync())

        assertEquals(a, serverCurrent())
        assertEquals(listOf(b, c), serverQueue())

        // If the phone has no active episode, keep whatever remote current episode is already stored.
        phone.library.current = null
        phone.library.upNext = listOf(b)
        assertEquals(Outcome.OK, phone.sync())
        assertEquals(a, serverCurrent())
    }

    @Test
    fun thePhonesEpisodeWinsWhenItPlayedLast() = runTest {
        val phone = Phone("a")
        browserPlays(b, now - 60_000)
        phone.library.current = a
        phone.library.currentPlayedAt = now

        assertEquals(Outcome.OK, phone.sync())

        assertEquals(a, serverCurrent())
        assertEquals(phone.library.currentPlayedAt, serverPlayback().getLong("currentAt"))
    }

    @Test
    fun theBrowsersEpisodeStaysWhenItPlayedLast() = runTest {
        val phone = Phone("a")
        phone.library.busy = true
        val browserAt = now
        browserPlays(b, browserAt)
        phone.library.current = a
        phone.library.currentPlayedAt = browserAt - 1
        val revision = server.queueRevision

        assertEquals(Outcome.OK, phone.sync())
        assertEquals("nothing to send", revision, server.queueRevision)

        // Also when Up Next changed here, so the list has to be sent.
        phone.library.upNext = listOf(c)
        assertEquals(Outcome.OK, phone.sync())
        assertEquals(listOf(c), serverQueue())
        assertEquals(b, serverCurrent())
        assertEquals(browserAt, serverPlayback().getLong("currentAt"))
    }

    @Test
    fun anEpisodeFinishedInTheBrowserDoesntComeBackFromThePhone() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        phone.library.currentPlayedAt = now
        phone.sync()
        val finishedAt = now
        browserPlays(null, finishedAt)

        phone.library.upNext = listOf(c)
        assertEquals(Outcome.OK, phone.sync())
        assertEquals(null, serverCurrent())
        assertEquals(finishedAt, serverPlayback().getLong("currentAt"))

        phone.library.currentPlayedAt = now
        assertEquals(Outcome.OK, phone.sync())
        assertEquals("played again on the phone", a, serverCurrent())
    }

    private suspend fun browserListens(key: String, positionMs: Long, played: Boolean = false, atMs: Long = now) {
        val (feed, guid) = key.split("\n")
        browserPush("playback", key, FakeLibrary.playback(feed, guid, positionMs, played, atMs))
    }

    @Test
    fun nowPlayingFollowsWhatTheBrowserPlayedLast() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        phone.library.currentPlayedAt = now
        phone.library.upNext = listOf(b, c)
        phone.sync()

        browserPlays(c, now, items = listOf(b, c))
        assertEquals(Outcome.OK, phone.sync())

        assertEquals(c, phone.library.current)
        assertEquals("the unfinished one is kept, and the one that's playing isn't also coming up", listOf(a, b), phone.library.upNext)
        assertEquals(listOf(a, b), serverQueue())
        assertEquals("the phone doesn't claim it, so the browser stays ahead", c, serverCurrent())
        val revision = server.queueRevision
        repeat(2) { assertEquals(Outcome.OK, phone.sync()) }
        assertEquals("nothing is sent back and forth", revision, server.queueRevision)
        assertEquals(c, phone.library.current)

        // Played on here, then something else: the browser hears about that one.
        phone.library.current = a
        phone.library.upNext = listOf(b)
        phone.library.currentPlayedAt = now
        assertEquals(Outcome.OK, phone.sync())
        assertEquals(a, serverCurrent())
    }

    @Test
    fun anEpisodeTheBrowserAddedAndPlayedGoesStraightToNowPlaying() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        phone.library.upNext = listOf(b)
        phone.sync()

        browserPlays(c, now, items = listOf(b, c))
        assertEquals(Outcome.OK, phone.sync())

        assertEquals(c, phone.library.current)
        assertEquals(listOf(a, b), phone.library.upNext)
        assertEquals(listOf(a, b), serverQueue())
    }

    @Test
    fun nowPlayingStaysWhileThePhoneIsPlayingOrHasAStationOn() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        phone.library.busy = true
        browserPlays(b, now)

        assertEquals(Outcome.OK, phone.sync())
        assertEquals(a, phone.library.current)
        assertEquals("nothing is looked up meanwhile", 0, phone.library.lookups)

        phone.library.busy = false
        assertEquals(Outcome.OK, phone.sync())
        assertEquals("it wasn't forgotten", b, phone.library.current)
    }

    @Test
    fun nowPlayingStaysWhenThePhonePlayedSomethingLater() = runTest {
        val phone = Phone("a")
        browserPlays(b, now - 60_000)
        phone.library.current = a // loaded, but the one played last was another
        phone.library.lastPlayedAt = now

        assertEquals(Outcome.OK, phone.sync())
        assertEquals(a, phone.library.current)
    }

    @Test
    fun theSameThingIsFollowedOnlyOnce() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        browserPlays(b, now)
        phone.sync()
        assertEquals(b, phone.library.current)

        phone.library.current = c // chosen on the phone, but not played yet
        assertEquals(Outcome.OK, phone.sync())
        assertEquals(c, phone.library.current)
    }

    @Test
    fun anEpisodeThePhoneNeverHadStartsWhereTheBrowserLeftIt() = runTest {
        val phone = Phone("a")
        phone.library.unknown += b
        browserListens(b, 754_000)
        browserPlays(b, now)

        assertEquals(Outcome.OK, phone.sync())

        assertEquals(b, phone.library.current)
        assertEquals(754, phone.library.progress[b]?.positionSec)
    }

    @Test
    fun anEpisodeThatCantBeFoundIsLookedForAgainLaterAndANewerOneAtOnce() = runTest {
        val phone = Phone("a")
        val elsewhere = "https://down.example/feed\n1"
        phone.library.downFeeds += "https://down.example/feed"
        browserPlays(elsewhere, now)
        repeat(3) { assertEquals(Outcome.OK, phone.sync()) }
        assertEquals(null, phone.library.current)
        assertEquals("not on every sync", 1, phone.library.lookups)
        assertEquals("the others still see it", elsewhere, serverCurrent())

        phone.library.downFeeds.clear()
        now += 3_600_000
        phone.sync()
        assertEquals(elsewhere, phone.library.current)

        phone.library.downFeeds += "https://down.example/feed"
        browserPlays("https://down.example/feed\n2", now)
        phone.sync()
        browserPlays(b, now)
        phone.sync()
        assertEquals(b, phone.library.current)
    }

    @Test
    fun finishingInTheBrowserMovesThePhoneOnToTheNextOne() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        phone.library.currentPlayedAt = now
        phone.library.upNext = listOf(b, c)
        phone.sync()

        browserListens(a, 0, played = true)
        browserPlays(null, now, items = listOf(b, c))
        assertEquals(Outcome.OK, phone.sync())

        assertEquals(b, phone.library.current)
        assertEquals(listOf(c), phone.library.upNext)
        assertEquals("b left the list, so it's shown as the current one", b, serverCurrent())
        assertEquals(listOf(c), serverQueue())
    }

    @Test
    fun finishingTheLastOneInTheBrowserEmptiesNowPlaying() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        phone.library.currentPlayedAt = now
        phone.sync()

        browserListens(a, 0, played = true)
        browserPlays(null, now)
        assertEquals(Outcome.OK, phone.sync())

        assertEquals(null, phone.library.current)
        assertEquals(null, serverCurrent())
    }

    @Test
    fun aFinishedEpisodeMakesWayWithoutGoingBackToUpNext() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        phone.library.currentPlayedAt = now
        phone.library.upNext = listOf(b, c)
        phone.sync()

        browserListens(a, 0, played = true)
        browserPlays(b, now, items = listOf(b, c))
        assertEquals(Outcome.OK, phone.sync())

        assertEquals(b, phone.library.current)
        assertEquals(listOf(c), phone.library.upNext)
    }

    @Test
    fun aListSavedMeanwhileDoesntPutTheCurrentEpisodeBackInUpNext() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        phone.library.upNext = listOf(b)
        phone.sync()
        browserPlays(c, now, items = listOf(b, c))
        val playedAt = now
        var first = true
        server.onGetQueue = { if (first) { first = false; browserPlays(c, playedAt, items = listOf(c, b)) } }

        assertEquals(Outcome.OK, phone.sync())
        assertEquals(c, phone.library.current)
        assertFalse(c in phone.library.upNext)
        assertFalse(c in serverQueue())
        assertEquals(setOf(a, b), serverQueue().toSet())
    }

    @Test
    fun aQueueWithoutATimeCountsAsOldest() = runTest {
        val phone = Phone("a")
        browserPlays(b, atMs = null)
        phone.library.current = a

        assertEquals(Outcome.OK, phone.sync())

        assertEquals(a, serverCurrent())
        assertEquals(0L, serverPlayback().getLong("currentAt"))
    }

    @Test
    fun theSameEpisodeIsntSentAgainWhileItKeepsPlaying() = runTest {
        val phone = Phone("a")
        phone.library.current = a
        phone.library.currentPlayedAt = now
        phone.sync()
        val revision = server.queueRevision

        repeat(3) {
            phone.library.currentPlayedAt = now
            assertEquals(Outcome.OK, phone.sync())
        }

        assertEquals(revision, server.queueRevision)
    }

    @Test
    fun webSyncStateRoundTripsUploadedTranscripts() {
        val state = WebSyncState().apply {
            reset("acct-1")
            uploadedTranscripts += "1".repeat(64)
            uploadedTranscripts += "2".repeat(64)
        }
        val restored = WebSyncState.fromJson(state.toJson())
        assertEquals(setOf("1".repeat(64), "2".repeat(64)), restored.uploadedTranscripts)

        // Older VERSION=2 state JSON without uploadedTranscripts still loads cleanly.
        val legacy = JSONObject(state.toJson()).apply { remove("uploadedTranscripts") }.toString()
        assertTrue(WebSyncState.fromJson(legacy).uploadedTranscripts.isEmpty())
    }
}
