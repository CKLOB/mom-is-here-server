package com.cklob.momishere.global.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JwtProviderTest {
    private val jwtProvider =
        JwtProvider(
            JwtProperties(
                secret = "test-secret-key-for-jwt-provider-unit-test-only-32bytes",
                accessTokenExpirationMinutes = 30,
                refreshTokenExpirationDays = 14,
            ),
        )

    @Test
    fun `발급한 토큰을 그대로 검증하면 같은 회원 id가 나온다`() {
        val token = jwtProvider.createAccessToken(42L)

        assertEquals(42L, jwtProvider.parseMemberId(token))
    }

    @Test
    fun `형식이 깨진 토큰은 null이다`() {
        assertNull(jwtProvider.parseMemberId("not-a-jwt"))
    }

    @Test
    fun `다른 비밀키로 서명된 토큰은 null이다`() {
        val otherProvider =
            JwtProvider(
                JwtProperties(
                    secret = "a-completely-different-secret-key-for-this-test-32b",
                    accessTokenExpirationMinutes = 30,
                    refreshTokenExpirationDays = 14,
                ),
            )
        val token = otherProvider.createAccessToken(42L)

        assertNull(jwtProvider.parseMemberId(token))
    }
}
