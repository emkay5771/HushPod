package app.hushpod.api.sync.websync

import app.hushpod.api.sync.websync.WebSyncRecovery.Outcome
import app.hushpod.api.sync.websync.WebSyncRecovery.Problem
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** Item 12: a lost phone's account moves to a new phone, whatever goes wrong on the way. */
class WebSyncRecoveryTest {
    private val oldSecret = ByteArray(32) { 1 }
    private val oldKey = WebSyncCrypto.deriveSyncKey(oldSecret)
    private val oldHmac = WebSyncCrypto.deriveRecordHmacKey(oldKey)
    private val recoveryKey = WebSyncCrypto.encodeRecoveryKey(oldSecret)

    private data class Row(val seq: Int, val type: String, val keyHash: String, val clientTs: Long, val payload: String, val deleted: Boolean)

    private class Account(var tokenHash: String, var rows: List<Row>, var seq: Int, var queueRevision: Int, var queuePayload: String?)

    private lateinit var account: Account

    /** The gateway's recovery routes (routes/webSyncAuth.ts), in memory. */
    private inner class Server : RecoveryServer {
        val staged = LinkedHashMap<String, Row>()
        var finishFails: (() -> Unit)? = null
        var finishReplyLost = false
        var refuseWith: String? = null
        var beforeFinish: () -> Unit = {}

        private fun error(code: Int, name: String) = WebSyncApiClient.ApiResult(code, JSONObject().put("error", name))
        private fun ok(body: JSONObject) = WebSyncApiClient.ApiResult(200, body)
        private fun known(token: String) = WebSyncCrypto.sha256Hex(token) == account.tokenHash

        override suspend fun begin(oldAuthToken: String, afterSeq: Int): WebSyncApiClient.ApiResult {
            if (!known(oldAuthToken)) return error(403, "FORBIDDEN")
            val rest = account.rows.filter { it.seq > afterSeq }.sortedBy { it.seq }
            val page = rest.take(2)
            return ok(
                JSONObject()
                    .put("syncSeq", account.seq)
                    .put("records", JSONArray(page.map {
                        JSONObject().put("recordType", it.type).put("recordKeyHash", it.keyHash).put("serverSeq", it.seq)
                            .put("clientTs", it.clientTs).put("scanVersion", JSONObject.NULL).put("payload", it.payload).put("deleted", it.deleted)
                    }))
                    .put("nextAfterSeq", page.lastOrNull()?.seq ?: afterSeq)
                    .put("hasMore", rest.size > page.size)
                    .put("queue", account.queuePayload?.let { JSONObject().put("revision", account.queueRevision).put("payload", it) } ?: JSONObject.NULL),
            )
        }

        override suspend fun stage(oldAuthToken: String, newAuthTokenHash: String, records: JSONArray, reset: Boolean): WebSyncApiClient.ApiResult {
            if (!known(oldAuthToken)) return error(403, "FORBIDDEN")
            if (reset) staged.clear()
            records.objects().forEach {
                staged["${it.getString("recordType")}|${it.getString("recordKeyHash")}"] =
                    Row(0, it.getString("recordType"), it.getString("recordKeyHash"), it.getLong("clientTs"), it.getString("payload"), it.getBoolean("deleted"))
            }
            return ok(JSONObject().put("stagedCount", staged.size))
        }

        override suspend fun finish(body: JSONObject): WebSyncApiClient.ApiResult {
            beforeFinish().also { beforeFinish = {} }
            finishFails?.let { finishFails = null; it() }
            if (!known(body.getString("oldAuthToken"))) return error(403, "FORBIDDEN")
            refuseWith?.let { return error(409, it) }
            if (body.getInt("expectedSyncSeq") != account.seq) return error(409, "ACCOUNT_CHANGED")
            if (body.has("stagedCount") && body.getInt("stagedCount") != staged.size) return error(409, "STAGED_INCOMPLETE")
            account.tokenHash = body.getString("newAuthTokenHash")
            account.rows = staged.values.mapIndexed { i, r -> r.copy(seq = account.seq + i + 1) }
            account.queuePayload = body.optJSONObject("queue")?.getString("payload")
            if (finishReplyLost) {
                finishReplyLost = false
                throw IOException("reply lost")
            }
            return ok(JSONObject().put("recovered", true).put("recoveredAtMs", 123L))
        }

        override suspend fun login(authToken: String) = if (known(authToken)) ok(JSONObject()) else error(401, "UNAUTHORIZED")
    }

    private class Pending : PendingSecret {
        var waiting: ByteArray? = null
        var active: ByteArray? = null
        override fun load() = waiting
        override fun save(secret: ByteArray) { waiting = secret }
        override fun promote() { active = waiting; waiting = null }
    }

    private val server = Server()
    private val pending = Pending()
    private val feeds = (1..5).map { "https://$it.example/feed" }

    private fun row(seq: Int, feed: String, withName: Boolean = true): Row {
        val json = JSONObject().put("feedUrl", feed).apply { if (withName) put("_rk", feed) }.toString()
        return Row(seq, "subscription", WebSyncCrypto.hmacKeyHash(oldHmac, feed), 1000L + seq, WebSyncCrypto.compressAndEncrypt(oldKey, json), false)
    }

    @Before
    fun setUp() {
        account = Account(
            tokenHash = WebSyncCrypto.sha256Hex(WebSyncCrypto.deriveAuthToken(oldSecret)),
            // The first one is from before records carried their own name.
            rows = feeds.mapIndexed { i, f -> row(i + 1, f, withName = i > 0) },
            seq = 5,
            queueRevision = 4,
            queuePayload = WebSyncCrypto.compressAndEncrypt(oldKey, """{"items":[]}"""),
        )
    }

    /** Everything can be opened, and has the name the new phone will look for. */
    private fun assertMoved(feeds: List<String> = this.feeds) {
        val newKey = WebSyncCrypto.deriveSyncKey(pending.active!!)
        val newHmac = WebSyncCrypto.deriveRecordHmacKey(newKey)
        assertEquals(feeds, account.rows.map { JSONObject(WebSyncCrypto.decryptAndDecompress(newKey, it.payload)).getString("feedUrl") })
        assertEquals(feeds.map { WebSyncCrypto.hmacKeyHash(newHmac, it) }, account.rows.map { it.keyHash })
        assertEquals("""{"items":[]}""", WebSyncCrypto.decryptAndDecompress(newKey, account.queuePayload!!))
    }

    @Test
    fun everythingMovesToANewKey_overSeveralPages() = runTest {
        val result = WebSyncRecovery(server, pending).recover(recoveryKey) as Outcome.Recovered
        assertMoved()
        assertNotEquals(recoveryKey, result.recoveryKey)
        assertEquals(WebSyncCrypto.encodeRecoveryKey(pending.active!!), result.recoveryKey)
        assertEquals(123L, result.recoveredAtMs)
        assertEquals(Outcome.Failed(Problem.KEY_NOT_FOUND), WebSyncRecovery(server, Pending()).recover(recoveryKey))
    }

    @Test
    fun aLostLastReply_stillEndsRecovered() = runTest {
        server.finishReplyLost = true
        assertTrue(WebSyncRecovery(server, pending).recover(recoveryKey) is Outcome.Recovered)
        assertMoved()
    }

    @Test
    fun whenTheConnectionStaysDownAfterTheLastStep_tryingAgainFindsItDone() = runTest {
        val flaky = object : RecoveryServer by server {
            var down = false
            override suspend fun finish(body: JSONObject) = try { server.finish(body) } catch (e: IOException) { down = true; throw e }
            override suspend fun login(authToken: String) = if (down) { down = false; throw IOException("down") } else server.login(authToken)
        }
        server.finishReplyLost = true
        assertEquals(Outcome.Failed(Problem.CONNECTION), WebSyncRecovery(flaky, pending).recover(recoveryKey))
        assertNull(pending.active)
        assertTrue(WebSyncRecovery(flaky, pending).recover(recoveryKey) is Outcome.Recovered)
        assertMoved()
    }

    @Test
    fun aFailureBeforeTheSwitch_leavesTheOldAccountWorking() = runTest {
        server.finishFails = { throw IOException("no connection") }
        assertEquals(Outcome.Failed(Problem.CONNECTION), WebSyncRecovery(server, pending).recover(recoveryKey))
        assertEquals(5, account.rows.size)
        assertEquals(WebSyncCrypto.sha256Hex(WebSyncCrypto.deriveAuthToken(oldSecret)), account.tokenHash)
        assertTrue(WebSyncRecovery(server, pending).recover(recoveryKey) is Outcome.Recovered)
        assertMoved()
    }

    @Test
    fun aChangeFromABrowserInBetween_isIncluded() = runTest {
        server.beforeFinish = {
            account.seq = 6
            account.rows = account.rows + row(6, "https://late.example/feed")
        }
        assertTrue(WebSyncRecovery(server, pending).recover(recoveryKey) is Outcome.Recovered)
        assertMoved(feeds + "https://late.example/feed")
    }

    @Test
    fun aRecordNobodyCanOpen_doesNotBlockTheRest() = runTest {
        account.rows = account.rows + Row(6, "playback", "ff".repeat(32), 1, WebSyncCrypto.compressAndEncrypt(ByteArray(32), "{}"), false)
        account.seq = 6
        assertTrue(WebSyncRecovery(server, pending).recover(recoveryKey) is Outcome.Recovered)
        assertMoved()
    }

    @Test
    fun refusalsAreExplained_andNothingChanges() = runTest {
        assertEquals(Outcome.Failed(Problem.KEY_FORMAT), WebSyncRecovery(server, pending).recover("ABC"))
        val other = WebSyncCrypto.encodeRecoveryKey(ByteArray(32) { 9 })
        assertEquals(Outcome.Failed(Problem.KEY_NOT_FOUND), WebSyncRecovery(server, pending).recover(other))
        server.refuseWith = "TWO_ACTIVE_PLANS"
        assertEquals(Outcome.Failed(Problem.TWO_PLANS), WebSyncRecovery(server, pending).recover(recoveryKey))
        server.refuseWith = "SCAN_IN_PROGRESS"
        assertEquals(Outcome.Failed(Problem.SCAN_RUNNING), WebSyncRecovery(server, pending).recover(recoveryKey))
        assertEquals(5, account.rows.size)
        assertNull(pending.active)
    }
}
