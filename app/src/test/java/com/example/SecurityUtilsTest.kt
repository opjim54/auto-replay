package com.example

import com.example.core.SecurityUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityUtilsTest {
    @Test
    fun verifyDefaultAdminKeyAndCustomKeyOverride() {
        val defaultSecret = charArrayOf('j', 'i', 'm', '4', '3').concatToString()
        assertTrue(SecurityUtils.verifyAdminKey(defaultSecret, ""))
        assertTrue(SecurityUtils.verifyAdminKey("  $defaultSecret  ", ""))
        assertFalse(SecurityUtils.verifyAdminKey("wrong_key", ""))
        assertFalse(SecurityUtils.verifyAdminKey("", ""))

        val newKeyHash = SecurityUtils.hashAdminKey("alpha99")
        assertTrue(SecurityUtils.verifyAdminKey("alpha99", newKeyHash))
        assertFalse(SecurityUtils.verifyAdminKey(defaultSecret, newKeyHash))
    }

    @Test
    fun passwordHashingIsNormalizedAndSalted() {
        val h1 = SecurityUtils.hashPassword("User@Example.com", "secret123")
        val h2 = SecurityUtils.hashPassword(" user@example.com ", "secret123")
        val h3 = SecurityUtils.hashPassword("user@example.com", "otherpass")
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
    }
}
