package com.example.core

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Device-bound encryption for secrets at rest (API keys in Room, the backup passphrase in DataStore).
 * Uses an AES-256-GCM key that lives inside the Android Keystore and can never be exported.
 *
 * Values are stored as "enc:v1:<base64(iv | ciphertext)>". Plain legacy values (written by older
 * app versions) are still readable and are re-encrypted the next time they are saved.
 */
object KeystoreCrypto {
    private const val TAG = "KeystoreCrypto"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "echopilot_secret_store_v1"
    private const val PREFIX = "enc:v1:"
    private const val IV_LEN = 12

    fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    /** Encrypts [plain]; returns the input unchanged if it is blank or already encrypted. */
    fun encrypt(plain: String): String {
        if (plain.isBlank() || isEncrypted(plain)) return plain
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            PREFIX + Base64.encodeToString(iv + sealed, Base64.NO_WRAP)
        } catch (e: Exception) {
            // Never crash the app because of a broken vendor keystore; log without the secret.
            Log.e(TAG, "Keystore encryption unavailable (${e.javaClass.simpleName}); storing value unchanged")
            plain
        }
    }

    /** Decrypts values produced by [encrypt]; plain legacy values are returned as-is. */
    fun decrypt(stored: String): String {
        if (!isEncrypted(stored)) return stored
        return try {
            val raw = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, IV_LEN)
            val body = raw.copyOfRange(IV_LEN, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Unable to decrypt stored secret (${e.javaClass.simpleName})")
            ""
        }
    }
}

/**
 * Portable passphrase-based encryption for backup files (Google Drive / Download export).
 * PBKDF2-HMAC-SHA256 (210k iterations) -> AES-256-GCM. Only someone who knows the backup
 * password can read the API keys inside a backup.
 */
object PassphraseCrypto {
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    const val SCHEME = "pbkdf2-sha256-aesgcm-v1"

    fun encryptToJson(plain: String, passphrase: CharArray): JSONObject {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val kdf = availableKdf()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, derive(passphrase, salt, ITERATIONS, kdf), GCMParameterSpec(128, iv))
        val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("scheme", SCHEME)
            .put("kdf", kdf)
            .put("iterations", ITERATIONS)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(sealed, Base64.NO_WRAP))
    }

    /** Throws [javax.crypto.AEADBadTagException] (or another GeneralSecurityException) on a wrong passphrase. */
    fun decryptFromJson(obj: JSONObject, passphrase: CharArray): String {
        require(obj.optString("scheme") == SCHEME) { "Unsupported encryption scheme" }
        val salt = Base64.decode(obj.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(obj.getString("iv"), Base64.NO_WRAP)
        val data = Base64.decode(obj.getString("data"), Base64.NO_WRAP)
        val iterations = obj.optInt("iterations", ITERATIONS)
        val kdf = obj.optString("kdf", KDF_SHA256)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, derive(passphrase, salt, iterations, kdf), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data), Charsets.UTF_8)
    }

    private const val KDF_SHA256 = "PBKDF2WithHmacSHA256"
    private const val KDF_SHA1 = "PBKDF2WithHmacSHA1"

    /** PBKDF2-SHA256 needs API 26+; Android 7.x devices fall back to PBKDF2-SHA1 (still recorded in the file). */
    private fun availableKdf(): String =
        runCatching { SecretKeyFactory.getInstance(KDF_SHA256); KDF_SHA256 }.getOrDefault(KDF_SHA1)

    private fun derive(passphrase: CharArray, salt: ByteArray, iterations: Int, kdf: String): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        val bytes = SecretKeyFactory.getInstance(kdf).generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }
}
