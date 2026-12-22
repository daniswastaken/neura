package com.neura.aura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordHasherTest {

    @Test
    fun hash_isDeterministicForSameSalt() {
        val h1 = PasswordHasher.hash("secret123", "abcd")
        val h2 = PasswordHasher.hash("secret123", "abcd")
        assertEquals(h1, h2)
    }

    @Test
    fun generateSalt_producesUniqueSalts() {
        val s1 = PasswordHasher.generateSalt()
        val s2 = PasswordHasher.generateSalt()
        assertEquals(32, s1.length)
        assertNotEquals(s1, s2)
    }

    @Test
    fun verify_matchesExactPasswordOnly() {
        val salt = PasswordHasher.generateSalt()
        val expected = PasswordHasher.hash("focus 2026!✨", salt)
        assertTrue(PasswordHasher.verify("focus 2026!✨", salt, expected))
        assertFalse(PasswordHasher.verify("focus 2026!", salt, expected))
        assertFalse(PasswordHasher.verify("FOCUS 2026!✨", salt, expected))
        assertFalse(PasswordHasher.verify("", salt, expected))
        assertFalse(PasswordHasher.verify("focus 2026!✨", "", expected))
    }
}
