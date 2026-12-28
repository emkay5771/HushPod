package app.hushpod.api.sync.websync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.NamedParameterSpec
import java.util.Base64

class WebSyncCryptoTest {

    @Test
    fun recoveryKey_roundtripsFull256BitSecret() {
        val secret = WebSyncCrypto.generateAccountSecret()
        assertEquals(32, secret.size)

        val formatted = WebSyncCrypto.encodeRecoveryKey(secret)
        assertEquals(52, formatted.replace("-", "").length)

        val decoded = WebSyncCrypto.decodeRecoveryKey("  ${formatted.lowercase().replace('-', ' ')}  ")
        assertArrayEquals(secret, decoded)
    }

    @Test
    fun hkdfDerivedKeys_areDistinctAndDeterministic() {
        val secret = WebSyncCrypto.generateAccountSecret()
        val authToken = WebSyncCrypto.deriveAuthToken(secret)
        val syncKey = WebSyncCrypto.deriveSyncKey(secret)
        val hmacKey = WebSyncCrypto.deriveRecordHmacKey(syncKey)

        assertEquals(64, authToken.length)
        assertEquals(32, syncKey.size)
        assertEquals(32, hmacKey.size)
        assertFalse(authToken == WebSyncCrypto.hmacKeyHash(hmacKey, "https://example.com/feed.xml"))
        assertEquals(
            WebSyncCrypto.hmacKeyHash(hmacKey, "https://example.com/feed.xml"),
            WebSyncCrypto.hmacKeyHash(hmacKey, "https://example.com/feed.xml"),
        )
    }

    @Test
    fun compressAndEncrypt_roundtripsJsonPayload() {
        val syncKey = WebSyncCrypto.deriveSyncKey(WebSyncCrypto.generateAccountSecret())
        val original = """{"feed":"https://example.com/feed.xml","pos":2412000,"note":"repeated text repeated text"}"""
        val envelope = WebSyncCrypto.compressAndEncrypt(syncKey, original)
        val decrypted = WebSyncCrypto.decryptAndDecompress(syncKey, envelope)
        assertEquals(original, decrypted)
    }

    @Test
    fun pairingCode_isAlwaysSixDigits() {
        repeat(25) {
            val code = WebSyncCrypto.generatePairingCode()
            assertTrue("Expected 6 digits, got $code", code.matches(Regex("^\\d{6}$")))
        }
    }

    @Test
    fun wrapSyncKeyForBrowser_roundtripsAndRejectsWrongSessionOrKey() {
        val kpg = KeyPairGenerator.getInstance("XDH")
        kpg.initialize(NamedParameterSpec.X25519)
        val browserPair = kpg.generateKeyPair()
        val otherPair = kpg.generateKeyPair()
        val browserPubB64 = Base64.getEncoder().encodeToString(
            WebSyncCrypto.extractRawX25519PublicKey(browserPair.public.encoded)
        )
        val otherPubB64 = Base64.getEncoder().encodeToString(
            WebSyncCrypto.extractRawX25519PublicKey(otherPair.public.encoded)
        )

        val syncKey = WebSyncCrypto.deriveSyncKey(WebSyncCrypto.generateAccountSecret())
        val wrapped = WebSyncCrypto.wrapSyncKeyForBrowser(syncKey, browserPubB64, "ps_session_123")
        assertFalse(wrapped.contains(Base64.getEncoder().encodeToString(syncKey)))

        val unwrapped = WebSyncCrypto.unwrapSyncKey(
            browserPair.private,
            browserPubB64,
            "ps_session_123",
            wrapped,
        )
        assertArrayEquals(syncKey, unwrapped)

        val wrongSession = runCatching {
            WebSyncCrypto.unwrapSyncKey(browserPair.private, browserPubB64, "ps_other_session", wrapped)
        }
        assertTrue("Expected AAD failure for wrong sessionId", wrongSession.isFailure)

        val wrongKey = runCatching {
            WebSyncCrypto.unwrapSyncKey(otherPair.private, otherPubB64, "ps_session_123", wrapped)
        }
        assertTrue("Expected failure for wrong recipient key", wrongKey.isFailure)
    }
}
