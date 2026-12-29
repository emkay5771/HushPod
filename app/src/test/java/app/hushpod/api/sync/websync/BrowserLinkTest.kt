package app.hushpod.api.sync.websync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class BrowserLinkTest {
    private val key = ByteArray(32) { (it * 7 + 250).toByte() }
    private val standardKey = Base64.getEncoder().encodeToString(key)
    private val tail = "ps_0f8fad5b." + Base64.getUrlEncoder().withoutPadding().encodeToString(key)

    private fun assertLinks(text: String) {
        val payload = WebSyncManager.parseQrPayload(text)
        assertEquals("ps_0f8fad5b", payload?.sessionId)
        assertEquals(standardKey, payload?.webPubKeyBase64)
    }

    @Test
    fun `reads the web link, the app link and the old code`() {
        assertLinks("https://hushpod.app/link#$tail")
        assertLinks("hushpod://link#$tail")
        assertLinks(" https://hushpod.app/link#$tail\n")
        assertLinks("""{"s":"ps_0f8fad5b","k":"$standardKey"}""")
    }

    @Test
    fun `refuses other links and damaged codes`() {
        listOf(
            "",
            "hello",
            "https://hushpod.app/link",
            "https://hushpod.app/s#$tail",
            "https://example.com/link#$tail",
            "https://hushpod.app/link#ps_0f8fad5b.AAAA",
            "https://hushpod.app/link#.${tail.substringAfter('.')}",
            """{"s":"","k":"$standardKey"}""",
        ).forEach { assertNull(it, WebSyncManager.parseQrPayload(it)) }
    }

    @Test
    fun `tells a browser link from a station link`() {
        assertTrue(WebSyncManager.isBrowserLink("https://hushpod.app/link#$tail"))
        assertTrue(WebSyncManager.isBrowserLink("hushpod://link#$tail"))
        assertFalse(WebSyncManager.isBrowserLink("https://hushpod.app/s#abc"))
    }

    @Test
    fun `a code never prints itself`() {
        assertFalse(WebSyncManager.parseQrPayload("https://hushpod.app/link#$tail").toString().contains("ps_"))
    }
}
