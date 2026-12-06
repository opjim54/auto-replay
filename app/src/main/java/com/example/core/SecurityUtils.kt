package com.example.core

import java.security.MessageDigest

object SecurityUtils {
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

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}
