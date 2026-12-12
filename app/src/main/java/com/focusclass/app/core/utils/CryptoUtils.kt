package com.focusclass.app.core.utils

import java.security.MessageDigest
import java.security.SecureRandom

object CryptoUtils {

    private val secureRandom = SecureRandom()

    fun generateCardToken(byteLength: Int = 16): String {
        val bytes = ByteArray(byteLength)
        secureRandom.nextBytes(bytes)
        return bytes.toHexString()
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return hashBytes.toHexString()
    }

    fun constantTimeEquals(first: String?, second: String?): Boolean {
        if (first.isNullOrBlank() || second.isNullOrBlank()) return false
        return MessageDigest.isEqual(
            first.lowercase().toByteArray(Charsets.UTF_8),
            second.lowercase().toByteArray(Charsets.UTF_8)
        )
    }

    private fun ByteArray.toHexString(): String {
        val sb = StringBuilder(size * 2)
        for (byte in this) {
            sb.append(String.format("%02x", byte))
        }
        return sb.toString()
    }
}
