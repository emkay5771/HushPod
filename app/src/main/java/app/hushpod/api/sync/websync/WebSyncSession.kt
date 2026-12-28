package app.hushpod.api.sync.websync

import android.content.Context
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.billing.HushCastBillingGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Signed-in calls to HushPod Cloud. An expired login is renewed once and the call is made again. */
class WebSyncSession(context: Context) : WebSyncRemote {
    private val repository = HushCastBillingGraph.entitlementRepository(context)
    val api = WebSyncApiClient(HushCastPrefs.getCloudBaseUrl(context.applicationContext).trim().trimEnd('/'))

    suspend fun token(forceRefresh: Boolean = false): String = repository.ensureValidToken(forceRefresh).getOrThrow()

    suspend fun call(request: (api: WebSyncApiClient, token: String) -> WebSyncApiClient.ApiResult): WebSyncApiClient.ApiResult =
        withContext(Dispatchers.IO) {
            val first = request(api, token())
            if (first.code == 401) request(api, token(forceRefresh = true)) else first
        }

    override suspend fun pull(sinceSeq: Int) = call { api, token -> api.pullSync(token, sinceSeq) }

    override suspend fun push(clientNowMs: Long, records: JSONArray) = call { api, token -> api.pushSync(token, clientNowMs, records) }

    override suspend fun getQueue() = call { api, token -> api.getQueue(token) }

    override suspend fun postQueue(expectedRevision: Int, payload: String) =
        call { api, token -> api.postQueue(token, expectedRevision, payload) }
}
