package app.hushpod.api.sync.websync

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.security.GeneralSecurityException
import java.util.Base64

/** A file locked in the browser opens on the phone (web-player/test/crypto.test.mjs reads the same case). */
class WebSyncFileTest {
    private val shared = JSONObject(
        (File("../shared/sync-file-test-case.json").takeIf { it.exists() } ?: File("shared/sync-file-test-case.json")).readText(),
    )
    private val key = shared.getString("syncKeyHex").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val plain = Base64.getDecoder().decode(shared.getString("plainBase64"))
    private val locked = Base64.getDecoder().decode(shared.getString("lockedBase64"))
    private val context = shared.getString("context")

    @Test
    fun opensTheSharedLockedFile() = assertArrayEquals(plain, WebSyncCrypto.decryptBlob(key, locked, context))

    @Test
    fun locksAndOpensAgain() =
        assertArrayEquals(plain, WebSyncCrypto.decryptBlob(key, WebSyncCrypto.encryptBlob(key, plain, "x"), "x"))

    @Test
    fun aFileUnderAnotherNameOrChangedDoesNotOpen() {
        assertThrows(GeneralSecurityException::class.java) { WebSyncCrypto.decryptBlob(key, locked, "fingerprint|other") }
        val changed = locked.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertThrows(GeneralSecurityException::class.java) { WebSyncCrypto.decryptBlob(key, changed, context) }
    }
}
