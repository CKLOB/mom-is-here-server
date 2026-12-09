package com.cklob.momishere.domain.auth.oauth

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleRefreshTokenCipherTest {
    private val cipher = cipherOf(keyOf(1))

    @Test
    fun `암호화한 값을 같은 키로 복호화하면 원문이 나온다`() {
        val encrypted = requireNotNull(cipher.encrypt("apple-refresh-token"))

        assertTrue(encrypted.startsWith("v1:"))
        assertFalse(encrypted.contains("apple-refresh-token"))
        assertEquals("apple-refresh-token", cipher.decrypt(encrypted))
    }

    @Test
    fun `같은 원문도 암호화할 때마다 값이 다르다`() {
        assertNotEquals(cipher.encrypt("apple-refresh-token"), cipher.encrypt("apple-refresh-token"))
    }

    @Test
    fun `다른 키로는 복호화하지 못한다`() {
        val encrypted = requireNotNull(cipher.encrypt("apple-refresh-token"))

        assertNull(cipherOf(keyOf(2)).decrypt(encrypted))
    }

    @Test
    fun `위조된 암호문은 거부한다`() {
        val encrypted = requireNotNull(cipher.encrypt("apple-refresh-token"))
        val bytes = Base64.getDecoder().decode(encrypted.removePrefix("v1:"))
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        val forged = "v1:" + Base64.getEncoder().encodeToString(bytes)

        assertNull(cipher.decrypt(forged))
    }

    @Test
    fun `형식이 다른 값은 거부한다`() {
        assertNull(cipher.decrypt("apple-refresh-token"))
        assertNull(cipher.decrypt("v1:not base64!"))
        assertNull(cipher.decrypt("v1:AAAA"))
    }

    @Test
    fun `키가 없으면 암호화도 복호화도 하지 않는다`() {
        val encrypted = requireNotNull(cipher.encrypt("apple-refresh-token"))
        val noKey = cipherOf("")

        assertFalse(noKey.configured)
        assertNull(noKey.encrypt("apple-refresh-token"))
        assertNull(noKey.decrypt(encrypted))
    }

    @Test
    fun `키가 32바이트 base64가 아니면 시작할 때 실패한다`() {
        assertFailsWith<IllegalArgumentException> { cipherOf(Base64.getEncoder().encodeToString(ByteArray(16))) }
        assertFailsWith<IllegalArgumentException> { cipherOf("not base64!") }
    }

    private fun keyOf(fill: Int): String = Base64.getEncoder().encodeToString(ByteArray(32) { fill.toByte() })

    private fun cipherOf(key: String) = AppleRefreshTokenCipher(OAuthProperties(apple = AppleProperties(refreshTokenKey = key)))
}
