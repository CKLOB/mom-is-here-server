package com.cklob.momishere.domain.ai.memory

import com.cklob.momishere.domain.consent.ConsentRevokedEvent
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.ai.client.models.MemoryFact
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MemoryServiceTest {
    private val repository = mock(AiMemoryRepository::class.java)
    private val consentService = mock(ConsentService::class.java)
    private val now = Instant.parse("2026-12-23T00:00:00Z")
    private val agreedAt = now.minusSeconds(3600)
    private val facts = listOf(MemoryFact("FOOD_AVOID", "오이"))

    @Test
    fun `서버 설정이 꺼져 있으면 동의했어도 쓰거나 저장하지 않는다`() {
        val service = service(enabled = false)

        assertFalse(service.isActive(1L))
        assertEquals(emptyList(), service.listForAi(1L))
        service.remember(1L, now, facts)
        verifyNoInteractions(repository, consentService)
    }

    @Test
    fun `동의하지 않은 회원의 것은 쓰거나 저장하지 않는다`() {
        val service = service()

        assertFalse(service.isActive(1L))
        assertEquals(emptyList(), service.listForAi(1L))
        service.remember(1L, now, facts)
        verify(repository, never()).findAllByMemberId(1L)
    }

    @Test
    fun `잠근 뒤 동의를 다시 확인하고 저장한다`() {
        agree()

        service().remember(1L, now, facts)

        val order = inOrder(repository, consentService)
        order.verify(repository).lockByMemberId(1L)
        order.verify(consentService).agreedAt(1L, ConsentType.AI_MEMORY)
        order.verify(repository).findAllByMemberId(1L)
        assertEquals(listOf("오이"), saved().map { it.content })
    }

    @Test
    fun `철회했다가 다시 동의하기 전에 한 말은 저장하지 않는다`() {
        agree()

        service().remember(1L, agreedAt.minusSeconds(1), facts)

        assertEquals(emptyList(), saved())
    }

    @Test
    fun `저장이 실패해도 예외를 던지지 않는다`() {
        agree()
        given(repository.lockByMemberId(1L)).willThrow(DataAccessResourceFailureException("db"))
        given(consentService.isAgreed(2L, ConsentType.AI_MEMORY)).willThrow(DataAccessResourceFailureException("db"))

        service().remember(1L, now, facts)
        assertFalse(service().isActive(2L))
    }

    @Test
    fun `AI에는 종류를 붙인 문장으로 보낸다`() {
        agree()
        given(repository.findAllByMemberIdAndContentIsNotNullOrderByCreatedAtDescIdDesc(1L)).willReturn(
            listOf(memory(MemoryKind.FOOD_AVOID, "오이", id = 5L), memory(MemoryKind.HOME_TYPE, "원룸", id = 6L)),
        )

        assertTrue(service().isActive(1L))
        assertEquals(listOf("못 먹거나 안 먹는 음식: 오이", "사는 집: 원룸"), service().listForAi(1L))
    }

    @Test
    fun `설정이 꺼져 있거나 철회했어도 목록을 보고 지울 수 있고 남의 것은 404다`() {
        given(repository.findAllByMemberIdAndContentIsNotNullOrderByCreatedAtDescIdDesc(1L)).willReturn(
            listOf(memory(MemoryKind.FOOD_AVOID, "오이", id = 5L)),
        )
        given(repository.forget(5L, 1L)).willReturn(1)
        val service = service(enabled = false)

        assertEquals(listOf(MemoryResDto(5L, MemoryKind.FOOD_AVOID, "오이", "못 먹거나 안 먹는 음식: 오이", now)), service.list(1L))
        service.delete(1L, 5L)
        service.deleteAll(1L)
        verify(repository).forgetAll(1L)
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.delete(2L, 5L) }.status)
    }

    @Test
    fun `기억 동의를 철회했을 때만 기억을 지운다`() {
        service().onConsentRevoked(ConsentRevokedEvent(1L, ConsentType.VOICE))
        verifyNoInteractions(repository)

        service().onConsentRevoked(ConsentRevokedEvent(1L, ConsentType.AI_MEMORY))
        val order = inOrder(repository)
        order.verify(repository).lockByMemberId(1L)
        order.verify(repository).deleteRemembered(1L)
    }

    private fun agree() {
        given(consentService.isAgreed(1L, ConsentType.AI_MEMORY)).willReturn(true)
        given(consentService.agreedAt(1L, ConsentType.AI_MEMORY)).willReturn(agreedAt)
    }

    private fun saved(): List<AiMemory> =
        org.mockito.Mockito
            .mockingDetails(repository)
            .invocations
            .filter { it.method.name == "saveAll" }
            .flatMap { it.getArgument<Iterable<AiMemory>>(0) }

    private fun memory(
        kind: MemoryKind,
        value: String,
        id: Long? = null,
    ) = AiMemory(memberId = 1L, kind = kind, contentHash = memoryHash(1L, kind, value), content = value, createdAt = now, id = id)

    private fun service(enabled: Boolean = true) =
        MemoryService(
            repository = repository,
            consentService = consentService,
            properties = MemoryProperties(enabled),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )
}
