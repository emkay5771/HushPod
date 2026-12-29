package app.hushpod.api.sync.websync

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Base64

@RunWith(AndroidJUnit4::class)
class WebSyncCryptoAndroidTest {

    @Test
    fun wrapAndUnwrapSyncKey_worksOnAndroidConscrypt() {
        val browserPair = WebSyncCrypto.generateX25519KeyPair()
        val browserPubRaw = WebSyncCrypto.extractRawX25519PublicKey(browserPair.public.encoded)
        assertEquals(32, browserPubRaw.size)
        val browserPubB64 = Base64.getEncoder().encodeToString(browserPubRaw)

        val syncKey = WebSyncCrypto.deriveSyncKey(WebSyncCrypto.generateAccountSecret())
        val wrapped = WebSyncCrypto.wrapSyncKeyForBrowser(syncKey, browserPubB64, "ps_android_test_1")
        assertFalse(wrapped.contains(Base64.getEncoder().encodeToString(syncKey)))

        val unwrapped = WebSyncCrypto.unwrapSyncKey(
            browserPair.private,
            browserPubB64,
            "ps_android_test_1",
            wrapped,
        )
        assertArrayEquals(syncKey, unwrapped)
    }

    @Test
    fun wrapSyncKey_worksWithRfc7748PublicKey() {
        // RFC 7748 section 6.1 Alice public key (32 bytes).
        val rfcPubHex = "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"
        val rfcPubRaw = ByteArray(rfcPubHex.length / 2) { i ->
            rfcPubHex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        val rfcPubB64 = Base64.getEncoder().encodeToString(rfcPubRaw)
        val syncKey = WebSyncCrypto.deriveSyncKey(WebSyncCrypto.generateAccountSecret())

        val wrapped = WebSyncCrypto.wrapSyncKeyForBrowser(syncKey, rfcPubB64, "ps_rfc7748_test")
        val json = JSONObject(wrapped)
        assertEquals(1, json.getInt("v"))
        assertTrue(json.getString("epk").isNotBlank())
        assertTrue(json.getString("n").isNotBlank())
        assertTrue(json.getString("c").isNotBlank())
        assertEquals(32, Base64.getDecoder().decode(json.getString("epk")).size)
    }
}
