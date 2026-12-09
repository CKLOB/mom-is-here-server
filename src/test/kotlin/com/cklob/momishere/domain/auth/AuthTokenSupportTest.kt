package com.cklob.momishere.domain.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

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
}
