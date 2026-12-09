package com.cklob.momishere.domain.auth.oauth

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Apple refresh token을 DB에 넣기 전에 AES-256-GCM으로 암호화한다.
 * 저장 형식은 `v1:` + base64(IV 12바이트 + 암호문 + 인증 태그)다. IV는 값마다 새로 만든다.
 */
@Component
class AppleRefreshTokenCipher(
    properties: OAuthProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val random = SecureRandom()
    private val key: SecretKeySpec? =
        properties.apple.refreshTokenKey.takeIf { it.isNotBlank() }?.let {
            val bytes = Base64.getDecoder().decode(it.trim())
            require(bytes.size == KEY_BYTES) { "APPLE_REFRESH_TOKEN_KEY must be $KEY_BYTES bytes in base64" }
            SecretKeySpec(bytes, "AES")
        }

    val configured: Boolean
        get() = key != null

    /** 키가 없으면 null이다. */
    fun encrypt(plain: String): String? {
        val key = key ?: return null
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv)) }
        return PREFIX + Base64.getEncoder().encodeToString(iv + cipher.doFinal(plain.toByteArray()))
    }

    /** 키가 없거나, 형식이 다르거나, 다른 키로 암호화됐거나, 값이 바뀌었으면 null이다. */
    fun decrypt(stored: String): String? {
        val key = key ?: return null
        if (!stored.startsWith(PREFIX)) return null
        return try {
            val bytes = Base64.getDecoder().decode(stored.removePrefix(PREFIX))
            val cipher =
                Cipher.getInstance(TRANSFORMATION).apply {
                    init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
                }
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
        } catch (e: GeneralSecurityException) {
            log.warn("Failed to decrypt Apple refresh token: {}", e.javaClass.simpleName)
            null
        } catch (e: IllegalArgumentException) {
            log.warn("Stored Apple refresh token is malformed: {}", e.javaClass.simpleName)
            null
        }
    }

    private companion object {
        const val PREFIX = "v1:"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BYTES = 32
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
