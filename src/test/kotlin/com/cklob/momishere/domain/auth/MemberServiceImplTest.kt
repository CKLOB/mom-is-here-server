package com.cklob.momishere.domain.auth

import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import java.time.Instant
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MemberServiceImplTest {
    private val memberRepository = mock(MemberRepository::class.java)
    private val service = MemberServiceImpl(memberRepository)

    @Test
    fun `내 정보 조회는 온보딩 미완료 회원의 onboardingCompletedAt을 null로 돌려준다`() {
        val createdAt = Instant.parse("2026-12-01T00:00:00Z")
        val member = Member(email = "user@example.com", nickname = "민지", createdAt = createdAt, id = 1L)
        given(memberRepository.findById(1L)).willReturn(Optional.of(member))

        val res = service.getMe(1L)

        assertEquals(1L, res.id)
        assertEquals("user@example.com", res.email)
        assertEquals("민지", res.nickname)
        assertEquals(createdAt, res.createdAt)
        assertNull(res.onboardingCompletedAt)
    }

    @Test
    fun `내 정보 조회는 온보딩 완료 회원의 완료 시각을 돌려준다`() {
        val completedAt = Instant.parse("2026-12-02T10:00:00Z")
        val member = Member(email = null, nickname = "민지", onboardingCompletedAt = completedAt, id = 2L)
        given(memberRepository.findById(2L)).willReturn(Optional.of(member))

        val res = service.getMe(2L)

        assertEquals(completedAt, res.onboardingCompletedAt)
    }

    @Test
    fun `존재하지 않는 회원을 조회하면 404다`() {
        given(memberRepository.findById(99L)).willReturn(Optional.empty())

        val ex = assertFailsWith<ExpectedException> { service.getMe(99L) }
        assertEquals(HttpStatus.NOT_FOUND, ex.status)
    }

    @Test
    fun `온보딩 완료 처리는 처음 호출하면 완료 시각을 기록한다`() {
        val member = Member(email = "user@example.com", nickname = "민지", id = 1L)
        given(memberRepository.findById(1L)).willReturn(Optional.of(member))

        val res = service.completeOnboarding(1L)

        val completedAt = assertNotNull(res.onboardingCompletedAt)
        assertEquals(completedAt, member.onboardingCompletedAt)
    }

    @Test
    fun `온보딩 완료 처리는 이미 완료한 회원이 다시 호출해도 기존 완료 시각을 유지한다`() {
        val originalCompletedAt = Instant.parse("2026-12-01T12:30:00Z")
        val member = Member(email = "user@example.com", nickname = "민지", onboardingCompletedAt = originalCompletedAt, id = 1L)
        given(memberRepository.findById(1L)).willReturn(Optional.of(member))

        val res = service.completeOnboarding(1L)

        assertEquals(originalCompletedAt, res.onboardingCompletedAt)
        assertEquals(originalCompletedAt, member.onboardingCompletedAt)
    }

    @Test
    fun `존재하지 않는 회원이 온보딩 완료 처리를 호출하면 404다`() {
        given(memberRepository.findById(99L)).willReturn(Optional.empty())

        val ex = assertFailsWith<ExpectedException> { service.completeOnboarding(99L) }
        assertEquals(HttpStatus.NOT_FOUND, ex.status)
    }
}
