package com.cklob.momishere.domain.auth

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AuthTokenSupportTest {
    @Test
    fun `같은 토큰 원문은 같은 해시가 된다`() {
        val token = "sample-refresh-token-value"

        assertEquals(hashToken(token), hashToken(token))
    }

    @Test
    fun `다른 토큰 원문은 다른 해시가 된다`() {
        assertNotEquals(hashToken("token-a"), hashToken("token-b"))
    }

    @Test
    fun `생성한 토큰 값은 매번 다르다`() {
        assertNotEquals(generateRefreshTokenValue(), generateRefreshTokenValue())
    }

    @Test
    fun `만료 시각이 지나지 않았으면 만료가 아니다`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")

        assertFalse(isExpired(expiresAt = now.plusSeconds(60), now = now))
    }

    @Test
    fun `만료 시각이 지났으면 만료다`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")

        assertTrue(isExpired(expiresAt = now.minusSeconds(1), now = now))
    }
}
