package com.example.core

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object SecurityUtils {
    private const val V2_PREFIX = "pbkdf2"
    private const val V2_ITERATIONS = 120_000

    /**
     * v2 password hash: PBKDF2 with a random per-account salt (replaces the old static-salt SHA-256,
     * which was fast to brute-force if a backup file leaked). Format: pbkdf2$ALG$ITER$SALT$HASH.
     */
    fun hashPasswordV2(rawPassword: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val alg = pbkdfAlgorithm()
        val hash = pbkdf2(alg, rawPassword.toCharArray(), salt, V2_ITERATIONS)
        return listOf(V2_PREFIX, alg, V2_ITERATIONS.toString(), b64(salt), b64(hash)).joinToString("$")
    }

    fun isV2Hash(stored: String): Boolean = stored.startsWith("$V2_PREFIX$")

    /** Verifies v2 hashes and legacy v1 hashes (so existing accounts keep working and get upgraded). */
    fun verifyPassword(email: String, rawPassword: String, stored: String): Boolean {
        if (stored.isBlank()) return false
        if (!isV2Hash(stored)) return constantTimeEquals(hashPassword(email, rawPassword), stored)
        val parts = stored.split("$")
        if (parts.size != 5) return false
        val iterations = parts[2].toIntOrNull() ?: return false
        val salt = unb64(parts[3]) ?: return false
        val expected = parts[4]
        val actual = runCatching { b64(pbkdf2(parts[1], rawPassword.toCharArray(), salt, iterations)) }.getOrNull() ?: return false
        return constantTimeEquals(actual, expected)
    }

    private fun pbkdfAlgorithm(): String =
        if (runCatching { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256") }.isSuccess) "PBKDF2WithHmacSHA256"
        else "PBKDF2WithHmacSHA1"

    private fun pbkdf2(alg: String, password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance(alg).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(text: String): ByteArray? = runCatching { Base64.decode(text, Base64.NO_WRAP) }.getOrNull()

    private const val PASSWORD_SALT = "EchoPilot::UserAuth::v1:"
    private const val ADMIN_SALT = "EchoPilot::AdminVault::v1:"

    // Obfuscated key material — zero plaintext string literal in DEX or resources
    private val ENCODED_VAULT = intArrayOf(0x30, 0x08, 0x05, 0x5B, 0x45)
    private const val VAULT_SEED = 0x5A
    private const val VAULT_STEP = 7

    fun hashPassword(email: String, rawPassword: String): String {
        val normalized = "${PASSWORD_SALT}${email.trim().lowercase()}:${rawPassword}"
        return sha256Hex(normalized)
    }

    fun hashAdminKey(rawKey: String): String {
        val normalized = "${ADMIN_SALT}${rawKey.trim()}"
        return sha256Hex(normalized)
    }

    fun verifyAdminKey(candidate: String, storedCustomHash: String): Boolean {
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return false
        if (storedCustomHash.isNotBlank()) {
            return constantTimeEquals(hashAdminKey(trimmed), storedCustomHash)
        }
        val candidateBytes = trimmed.toByteArray(Charsets.UTF_8)
        if (candidateBytes.size != ENCODED_VAULT.size) return false
        var diff = 0
        for (i in ENCODED_VAULT.indices) {
            val expectedByte = ENCODED_VAULT[i] xor (VAULT_SEED + i * VAULT_STEP)
            diff = diff or (candidateBytes[i].toInt() xor expectedByte)
        }
        return diff == 0
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                val hex = (b.toInt() and 0xFF).toString(16)
                if (hex.length == 1) append('0')
                append(hex)
            }
        }
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}
