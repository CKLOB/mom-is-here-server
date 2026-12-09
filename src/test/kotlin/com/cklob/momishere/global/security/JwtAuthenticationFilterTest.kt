package com.cklob.momishere.global.security

import com.cklob.momishere.domain.auth.MemberRepository
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JwtAuthenticationFilterTest {
    private val jwtProvider =
        JwtProvider(
            JwtProperties(
                secret = "test-secret-key-for-jwt-provider-unit-test-only-32bytes",
                accessTokenExpirationMinutes = 30,
                refreshTokenExpirationDays = 14,
            ),
        )
    private val memberRepository = mock(MemberRepository::class.java)
    private val filter = JwtAuthenticationFilter(jwtProvider, memberRepository)

    @AfterTest
    fun clearContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `존재하는 회원의 토큰이면 인증된다`() {
        given(memberRepository.existsById(1L)).willReturn(true)

        filter.doFilter(requestWithToken(1L), MockHttpServletResponse(), MockFilterChain())

        assertEquals(1L, SecurityContextHolder.getContext().authentication?.principal)
    }

    @Test
    fun `탈퇴한 회원의 토큰이면 인증되지 않는다`() {
        given(memberRepository.existsById(2L)).willReturn(false)

        filter.doFilter(requestWithToken(2L), MockHttpServletResponse(), MockFilterChain())

        assertNull(SecurityContextHolder.getContext().authentication)
    }

    private fun requestWithToken(memberId: Long) =
        MockHttpServletRequest().apply {
            addHeader("Authorization", "Bearer ${jwtProvider.createAccessToken(memberId)}")
        }
}
