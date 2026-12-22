package com.cklob.momishere.domain.auth

import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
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
        assertEquals("민지", res.displayName)
        assertEquals(MemberLanguage.KO, res.language)
        assertEquals(createdAt, res.createdAt)
        assertNull(res.onboardingCompletedAt)
    }

    @Test
    fun `내 정보 조회는 온보딩 완료 회원의 완료 시각을 돌려준다`() {
        val completedAt = Instant.parse("2026-12-02T10:00:00Z")
        val member = Member(email = null, nickname = "민지", onboardingCompletedAt = completedAt, id = 2L)
        given(memberRepository.findById(2L)).willReturn(Optional.of(member))

        val res = service.getMe(2L)

        assertEquals("민지", res.displayName)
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

    @Test
    fun `표시 이름을 수정하면 앞뒤 공백을 지우고 저장하며 온보딩 완료 시각을 유지한다`() {
        val completedAt = Instant.parse("2026-12-02T10:00:00Z")
        val member = Member(email = null, nickname = "회원", onboardingCompletedAt = completedAt, id = 7L)
        given(memberRepository.findById(7L)).willReturn(Optional.of(member))

        val res = service.updateProfile(7L, UpdateMemberReqDto(displayName = "  민지 엄마  "))

        assertEquals("민지 엄마", res.displayName)
        assertEquals("민지 엄마", res.nickname)
        assertEquals("민지 엄마", member.nickname)
        assertEquals(completedAt, res.onboardingCompletedAt)
    }

    @Test
    fun `공백만 있는 표시 이름으로 수정하면 400이다`() {
        val member = Member(email = null, nickname = "민지", id = 7L)
        given(memberRepository.findById(7L)).willReturn(Optional.of(member))

        val ex = assertFailsWith<ExpectedException> { service.updateProfile(7L, UpdateMemberReqDto(displayName = "   ")) }

        assertEquals(HttpStatus.BAD_REQUEST, ex.status)
        assertEquals("민지", member.nickname)
    }

    @Test
    fun `50자를 넘는 표시 이름으로 수정하면 400이다`() {
        val member = Member(email = null, nickname = "민지", id = 7L)
        given(memberRepository.findById(7L)).willReturn(Optional.of(member))

        val ex =
            assertFailsWith<ExpectedException> {
                service.updateProfile(7L, UpdateMemberReqDto(displayName = "가".repeat(51)))
            }

        assertEquals(HttpStatus.BAD_REQUEST, ex.status)
        assertEquals("민지", member.nickname)
    }

    @Test
    fun `여러 회원의 표시 이름을 중복 없이 한 번에 조회한다`() {
        given(memberRepository.findAllById(listOf(1L, 2L)))
            .willReturn(
                listOf(
                    Member(email = null, nickname = "엄마", id = 1L),
                    Member(email = null, nickname = "민지", id = 2L),
                ),
            )

        val names = service.findDisplayNames(listOf(1L, 2L, 1L))

        assertEquals(mapOf(1L to "엄마", 2L to "민지"), names)
    }

    @Test
    fun `빈 목록으로 표시 이름을 조회하면 DB를 부르지 않는다`() {
        val names = service.findDisplayNames(emptyList())

        assertEquals(emptyMap(), names)
        verify(memberRepository, never()).findAllById(emptyList())
    }

    @Test
    fun `없는 회원의 표시 이름을 조회하면 null이다`() {
        given(memberRepository.findById(99L)).willReturn(Optional.empty())

        assertNull(service.findDisplayName(99L))
    }

    @Test
    fun `언어만 수정하면 기존 표시 이름을 유지하고 새 언어를 저장한다`() {
        val member = Member(email = "user@example.com", nickname = "민지", language = MemberLanguage.KO, id = 1L)
        given(memberRepository.findById(1L)).willReturn(Optional.of(member))

        val res = service.updateProfile(1L, UpdateMemberReqDto(language = MemberLanguage.EN))

        assertEquals("민지", res.displayName)
        assertEquals(MemberLanguage.EN, res.language)
        assertEquals(MemberLanguage.EN, member.language)
    }

    @Test
    fun `표시 이름과 언어를 함께 수정할 수 있다`() {
        val member = Member(email = "user@example.com", nickname = "민지", language = MemberLanguage.KO, id = 1L)
        given(memberRepository.findById(1L)).willReturn(Optional.of(member))

        val res = service.updateProfile(1L, UpdateMemberReqDto(displayName = "Minji", language = MemberLanguage.JA))

        assertEquals("Minji", res.displayName)
        assertEquals(MemberLanguage.JA, res.language)
        assertEquals("Minji", member.nickname)
        assertEquals(MemberLanguage.JA, member.language)
    }

    @Test
    fun `회원 언어 조회는 저장된 언어를 반환하고 회원이 없으면 KO를 반환한다`() {
        given(memberRepository.findById(1L)).willReturn(
            Optional.of(Member(email = null, nickname = "민지", language = MemberLanguage.JA, id = 1L)),
        )
        given(memberRepository.findById(99L)).willReturn(Optional.empty())

        assertEquals(MemberLanguage.JA, service.findLanguage(1L))
        assertEquals(MemberLanguage.KO, service.findLanguage(99L))
    }
}
