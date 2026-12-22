package com.neura.aura

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure-Kotlin salted SHA-256 password hasher (zero external dependencies, JVM-testable).
 */
object PasswordHasher {
    private val random = SecureRandom()

    fun generateSalt(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return toHex(bytes)
    }

    fun hash(password: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = "$salt:$password".toByteArray(Charsets.UTF_8)
        return toHex(digest.digest(input))
    }

    fun verify(password: String, salt: String, expectedHash: String): Boolean {
        if (salt.isEmpty() || expectedHash.isEmpty()) return false
        val actual = hash(password, salt).toByteArray(Charsets.UTF_8)
        val expected = expectedHash.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(actual, expected)
    }

    private fun toHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        val hex = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}

class NoteLockStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun saltKey(kind: NoteKind): String =
        if (kind == NoteKind.NOT_TODO) KEY_SALT else KEY_SALT_TODO

    private fun hashKey(kind: NoteKind): String =
        if (kind == NoteKind.NOT_TODO) KEY_HASH else KEY_HASH_TODO

    fun isLockEnabled(kind: NoteKind): Boolean =
        !prefs.getString(hashKey(kind), null).isNullOrEmpty() &&
            !prefs.getString(saltKey(kind), null).isNullOrEmpty()

    fun setPassword(kind: NoteKind, password: String) {
        val salt = PasswordHasher.generateSalt()
        val hash = PasswordHasher.hash(password, salt)
        prefs.edit()
            .putString(saltKey(kind), salt)
            .putString(hashKey(kind), hash)
            .apply()
    }

    fun verify(kind: NoteKind, password: String): Boolean {
        val salt = prefs.getString(saltKey(kind), "") ?: ""
        val hash = prefs.getString(hashKey(kind), "") ?: ""
        return PasswordHasher.verify(password, salt, hash)
    }

    fun clearPassword(kind: NoteKind) {
        prefs.edit().remove(saltKey(kind)).remove(hashKey(kind)).apply()
    }

    companion object {
        const val PREFS_NAME = "neura_note_lock"
        const val KEY_SALT = "salt"
        const val KEY_HASH = "hash"
        const val KEY_SALT_TODO = "salt_todo"
        const val KEY_HASH_TODO = "hash_todo"
    }
}
