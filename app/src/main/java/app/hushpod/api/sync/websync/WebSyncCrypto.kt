package app.hushpod.api.sync.websync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.InvalidAlgorithmParameterException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.NamedParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic primitives for HushPod Web Sync (wire-compatible with web-player/src/crypto.js).
 *
 * - Root secret: 256-bit random Account Secret (stored in Keystore-backed storage on Android).
 * - Recovery key: readable 52-char RFC-4648 Base32 encoding of that exact 256-bit secret.
 * - Derived keys via HKDF-SHA256:
 *     - authToken: sent to /v1/auth/secret (server stores SHA-256 hash only)
 *     - syncKey:   E2EE AES-256-GCM key — the ONLY key ever sent to linked browsers
 *     - recordKeyHmacKey: derived from syncKey to HMAC-hash record_key and R2 object keys
 */
object WebSyncCrypto {
    private val rng = SecureRandom()
    private val HKDF_SALT = "hushpod-web-sync-v1".toByteArray(Charsets.UTF_8)
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private const val GCM_TAG_BITS = 128
    private const val NONCE_BYTES = 12
    private const val BLOB_VERSION: Byte = 1
    private const val X25519_RAW_BYTES = 32
    // RFC 8410 DER SubjectPublicKeyInfo prefix for a raw 32-byte X25519 public key.
    private val X25519_SPKI_PREFIX = byteArrayOf(
        0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x6e, 0x03, 0x21, 0x00,
    )

    fun generateAccountSecret(): ByteArray {
        val bytes = ByteArray(32)
        rng.nextBytes(bytes)
        return bytes
    }

    fun generatePairingCode(): String {
        val n = rng.nextInt(1_000_000)
        return n.toString().padStart(6, '0')
    }

    fun encodeRecoveryKey(secret: ByteArray): String {
        require(secret.size == 32) { "Account secret must be 32 bytes (256 bits)" }
        val sb = StringBuilder(52)
        var buffer = 0
        var bitsLeft = 0
        for (b in secret) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                sb.append(BASE32_ALPHABET[(buffer ushr bitsLeft) and 0x1F])
            }
        }
        if (bitsLeft > 0) {
            sb.append(BASE32_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        }
        return sb.toString().chunked(4).joinToString("-")
    }

    fun decodeRecoveryKey(formatted: String): ByteArray {
        val cleaned = formatted.uppercase().filter { it in BASE32_ALPHABET }
        require(cleaned.length == 52) { "Recovery key must contain 52 Base32 characters" }
        val out = ByteArrayOutputStream(32)
        var buffer = 0
        var bitsLeft = 0
        for (ch in cleaned) {
            val value = BASE32_ALPHABET.indexOf(ch)
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                out.write((buffer ushr bitsLeft) and 0xFF)
            }
        }
        return out.toByteArray().copyOf(32)
    }

    fun deriveAuthToken(accountSecret: ByteArray): String {
        val keyBytes = hkdfSha256(accountSecret, HKDF_SALT, "auth-token".toByteArray(Charsets.UTF_8), 32)
        return toHex(keyBytes)
    }

    fun deriveSyncKey(accountSecret: ByteArray): ByteArray {
        return hkdfSha256(accountSecret, HKDF_SALT, "sync-key".toByteArray(Charsets.UTF_8), 32)
    }

    fun deriveRecordHmacKey(syncKey: ByteArray): ByteArray {
        return hkdfSha256(syncKey, HKDF_SALT, "record-key-hmac".toByteArray(Charsets.UTF_8), 32)
    }

    fun hmacKeyHash(recordHmacKey: ByteArray, rawKey: String): String {
        return toHex(hmacSha256(recordHmacKey, rawKey.toByteArray(Charsets.UTF_8)))
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return toHex(digest)
    }

    /**
     * Wraps the derived [syncKey] for a browser using an ephemeral X25519 key agreement,
     * HKDF-SHA256, and AES-256-GCM bound to [sessionId] and both public keys via AAD.
     *
     * Wire format matches `unwrapSyncKeyFromPhone` in `web-player/src/crypto.js`:
     * `{"v":1,"epk":"<phonePubB64>","n":"<nonceB64>","c":"<ciphertextB64>"}`
     */
    fun wrapSyncKeyForBrowser(
        syncKey: ByteArray,
        browserPubKeyBase64: String,
        sessionId: String,
    ): String {
        require(syncKey.size == 32) { "Sync key must be 32 bytes" }
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
        val b64Dec = Base64.getDecoder()
        val b64Enc = Base64.getEncoder()
        val browserPubRaw = b64Dec.decode(browserPubKeyBase64.trim())
        require(browserPubRaw.size == X25519_RAW_BYTES) {
            "Expected 32-byte raw X25519 public key, got ${browserPubRaw.size} bytes"
        }

        val ephPair = generateX25519KeyPair()
        val phonePubSpki = ephPair.public.encoded
        val phonePubRaw = extractRawX25519PublicKey(phonePubSpki)
        val phonePubB64 = b64Enc.encodeToString(phonePubRaw)
        val normalizedBrowserPubB64 = b64Enc.encodeToString(browserPubRaw)

        val sharedSecret = deriveX25519SharedSecret(ephPair.private, browserPubRaw)
        val context = "$sessionId|$phonePubB64|$normalizedBrowserPubB64"
        val wrapKey = hkdfSha256(
            sharedSecret,
            HKDF_SALT,
            "hushpod-pair-wrap-v1|$context".toByteArray(Charsets.UTF_8),
            32,
        )
        val nonce = ByteArray(NONCE_BYTES).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(wrapKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(syncKey)
        return """{"v":1,"epk":"$phonePubB64","n":"${b64Enc.encodeToString(nonce)}","c":"${b64Enc.encodeToString(ciphertext)}"}"""
    }

    internal fun unwrapSyncKey(
        recipientPrivateKey: PrivateKey,
        recipientPubKeyBase64: String,
        sessionId: String,
        wrappedJson: String,
    ): ByteArray {
        val phonePubB64 = Regex(""""epk"\s*:\s*"([^"]+)"""").find(wrappedJson)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Missing epk field in wrapped sync key")
        val nonceB64 = Regex(""""n"\s*:\s*"([^"]+)"""").find(wrappedJson)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Missing nonce field in wrapped sync key")
        val ctB64 = Regex(""""c"\s*:\s*"([^"]+)"""").find(wrappedJson)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Missing ciphertext field in wrapped sync key")

        val b64Dec = Base64.getDecoder()
        val b64Enc = Base64.getEncoder()
        val phonePubRaw = b64Dec.decode(phonePubB64)
        require(phonePubRaw.size == X25519_RAW_BYTES) { "Invalid ephemeral X25519 public key length" }
        val normalizedRecipientPubB64 = b64Enc.encodeToString(b64Dec.decode(recipientPubKeyBase64.trim()))
        val context = "$sessionId|$phonePubB64|$normalizedRecipientPubB64"
        val sharedSecret = deriveX25519SharedSecret(recipientPrivateKey, phonePubRaw)
        val wrapKey = hkdfSha256(
            sharedSecret,
            HKDF_SALT,
            "hushpod-pair-wrap-v1|$context".toByteArray(Charsets.UTF_8),
            32,
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(wrapKey, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, b64Dec.decode(nonceB64)),
        )
        cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(b64Dec.decode(ctB64))
    }

    internal fun generateX25519KeyPair(): KeyPair {
        return try {
            // Android Conscrypt (API 33+) and JDK 17 both support "X25519" directly without
            // initialize(NamedParameterSpec), which Conscrypt's OpenSSLXDHKeyPairGenerator rejects.
            KeyPairGenerator.getInstance("X25519").generateKeyPair()
        } catch (_: NoSuchAlgorithmException) {
            val kpg = KeyPairGenerator.getInstance("XDH")
            try {
                kpg.initialize(NamedParameterSpec.X25519, rng)
            } catch (_: InvalidAlgorithmParameterException) {
                // Conscrypt's XDH generator defaults to X25519 and rejects AlgorithmParameterSpec.
            } catch (_: UnsupportedOperationException) {
                // Same fallback on providers that ignore parameter specs for X25519.
            }
            kpg.generateKeyPair()
        }
    }

    internal fun extractRawX25519PublicKey(spki: ByteArray): ByteArray {
        require(spki.size == X25519_SPKI_PREFIX.size + X25519_RAW_BYTES) {
            "Unexpected X25519 SPKI length: ${spki.size}"
        }
        return spki.copyOfRange(X25519_SPKI_PREFIX.size, spki.size)
    }

    private fun deriveX25519SharedSecret(privateKey: PrivateKey, peerPubRaw: ByteArray): ByteArray {
        val spki = X25519_SPKI_PREFIX + peerPubRaw
        val kf = try {
            KeyFactory.getInstance("X25519")
        } catch (_: NoSuchAlgorithmException) {
            KeyFactory.getInstance("XDH")
        }
        val peerPubKey = kf.generatePublic(X509EncodedKeySpec(spki))
        val ka = try {
            KeyAgreement.getInstance("X25519")
        } catch (_: NoSuchAlgorithmException) {
            KeyAgreement.getInstance("XDH")
        }
        ka.init(privateKey)
        ka.doPhase(peerPubKey, true)
        return ka.generateSecret()
    }

    /** Compresses JSON with gzip before encrypting with AES-256-GCM (matches web-player/src/crypto.js). */
    fun compressAndEncrypt(syncKey: ByteArray, jsonPayload: String, keyVersion: Int = 1): String {
        val compressed = gzip(jsonPayload.toByteArray(Charsets.UTF_8))
        val nonce = ByteArray(NONCE_BYTES).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(syncKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        val ciphertext = cipher.doFinal(compressed)
        val b64 = Base64.getEncoder()
        return """{"v":$keyVersion,"n":"${b64.encodeToString(nonce)}","c":"${b64.encodeToString(ciphertext)}"}"""
    }

    fun decryptAndDecompress(syncKey: ByteArray, envelopeJson: String): String {
        val nonceB64 = Regex(""""n"\s*:\s*"([^"]+)"""").find(envelopeJson)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Missing nonce field in E2EE envelope")
        val ctB64 = Regex(""""c"\s*:\s*"([^"]+)"""").find(envelopeJson)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Missing ciphertext field in E2EE envelope")
        val b64 = Base64.getDecoder()
        val nonce = b64.decode(nonceB64)
        val ciphertext = b64.decode(ctB64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(syncKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        val compressed = cipher.doFinal(ciphertext)
        return String(gunzip(compressed), Charsets.UTF_8)
    }

    /**
     * Locks a file (matches encryptBlob in web-player/src/crypto.js): one version byte, the nonce, then
     * the contents. [context] says what the file is, so one stored file can't be passed off as another.
     */
    fun encryptBlob(syncKey: ByteArray, bytes: ByteArray, context: String): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(syncKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
        return byteArrayOf(BLOB_VERSION) + nonce + cipher.doFinal(bytes)
    }

    fun decryptBlob(syncKey: ByteArray, blob: ByteArray, context: String): ByteArray {
        require(blob.size > 1 + NONCE_BYTES && blob[0] == BLOB_VERSION) { "Unknown file format" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(syncKey, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, blob, 1, NONCE_BYTES),
        )
        cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(blob, 1 + NONCE_BYTES, blob.size - 1 - NONCE_BYTES)
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun gunzip(bytes: ByteArray): ByteArray {
        return GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = hmacSha256(salt, ikm)
        val out = ByteArrayOutputStream(length)
        var t = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            val input = ByteArrayOutputStream()
            input.write(t)
            input.write(info)
            input.write(counter)
            t = hmacSha256(prk, input.toByteArray())
            out.write(t)
            counter++
        }
        return out.toByteArray().copyOf(length)
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun toHex(bytes: ByteArray): String {
        val hex = CharArray(bytes.size * 2)
        val alphabet = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hex[i * 2] = alphabet[v ushr 4]
            hex[i * 2 + 1] = alphabet[v and 0x0F]
        }
        return String(hex)
    }
}
