package com.cklob.momishere.domain.consent

import com.cklob.momishere.domain.ai.memory.MemoryProperties
import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletion
import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletionWorker
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.Mockito.mock
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConsentServiceImplTest {
    private val calls = mutableListOf<Pair<String, TxState>>()
    private val transactionManager = InMemoryTransactionManager()
    private val service = service(memoryEnabled = false)
    private var latest: ConsentLog? = null

    private fun service(memoryEnabled: Boolean) =
        transactionalProxy<ConsentService>(
            ConsentServiceImpl(
                consentLogRepository =
                    mock(ConsentLogRepository::class.java) {
                        if (it.method.name == "save") {
                            calls += it.method.name to currentTxState()
                            it.getArgument<Any>(0)
                        } else {
                            latest
                        }
                    },
                eventPublisher = ApplicationEventPublisher { calls += it.javaClass.simpleName to currentTxState() },
                voiceDeletionWorker =
                    mock(VoiceDeletionWorker::class.java) {
                        calls += "voice.${it.method.name}" to currentTxState()
                        if (it.method.name == "enqueue") VoiceDeletion(providerVoiceId = "v") else null
                    },
                transactionTemplate = TransactionTemplate(transactionManager),
                memoryProperties = MemoryProperties(memoryEnabled),
            ),
            transactionManager,
        )

    @Test
    fun `음색 동의를 철회하면 음색 삭제 대기를 같은 트랜잭션에서 저장하고 공급자 삭제는 커밋 뒤 트랜잭션 밖에서 한다`() {
        service.updateConsent(1L, ConsentType.VOICE_CLONE, agreed = false)

        assertEquals(
            listOf(
                "save" to TxState.WRITABLE,
                "ConsentRevokedEvent" to TxState.WRITABLE,
                "voice.enqueue" to TxState.WRITABLE,
                "voice.attempt" to TxState.NONE,
            ),
            calls,
        )
    }

    @Test
    fun `다른 동의를 철회하면 음색을 지우지 않는다`() {
        service.updateConsent(1L, ConsentType.VOICE, agreed = false)

        assertEquals(listOf("save" to TxState.WRITABLE, "ConsentRevokedEvent" to TxState.WRITABLE), calls)
    }

    @Test
    fun `동의하면 철회 이벤트를 발행하지 않는다`() {
        service.updateConsent(1L, ConsentType.VOICE_CLONE, agreed = true)

        assertEquals(listOf("save" to TxState.WRITABLE), calls)
    }

    @Test
    fun `기억 기능이 꺼진 서버는 기억 동의를 숨기고 받지 않지만 철회는 받는다`() {
        assertFalse(service.listConsents(1L).any { it.consentType == ConsentType.AI_MEMORY })
        val e = assertFailsWith<ExpectedException> { service.updateConsent(1L, ConsentType.AI_MEMORY, agreed = true) }
        assertEquals(HttpStatus.FORBIDDEN, e.status)
        assertEquals(emptyList(), calls)

        service.updateConsent(1L, ConsentType.AI_MEMORY, agreed = false)
        assertEquals(listOf("save" to TxState.WRITABLE, "ConsentRevokedEvent" to TxState.WRITABLE), calls)
    }

    @Test
    fun `기억 기능을 켠 서버는 기억 동의를 보여 주고 받는다`() {
        val service = service(memoryEnabled = true)

        assertFalse(service.listConsents(1L).single { it.consentType == ConsentType.AI_MEMORY }.agreed)
        assertTrue(service.updateConsent(1L, ConsentType.AI_MEMORY, agreed = true).agreed)
    }

    @Test
    fun `철회한 적이 있고 다시 동의하지 않았을 때만 철회로 본다`() {
        assertFalse(service.hasWithdrawn(1L, ConsentType.FAMILY_CONNECT))

        latest = ConsentLog(memberId = 1L, consentType = ConsentType.FAMILY_CONNECT, agreed = true)
        assertFalse(service.hasWithdrawn(1L, ConsentType.FAMILY_CONNECT))

        latest = ConsentLog(memberId = 1L, consentType = ConsentType.FAMILY_CONNECT, agreed = false)
        assertTrue(service.hasWithdrawn(1L, ConsentType.FAMILY_CONNECT))
    }

    @Test
    fun `동의한 시각은 지금 동의한 상태일 때만 돌려준다`() {
        assertNull(service.agreedAt(1L, ConsentType.AI_MEMORY))

        latest = ConsentLog(memberId = 1L, consentType = ConsentType.AI_MEMORY, agreed = true)
        assertEquals(latest?.actedAt, service.agreedAt(1L, ConsentType.AI_MEMORY))

        latest = ConsentLog(memberId = 1L, consentType = ConsentType.AI_MEMORY, agreed = false)
        assertNull(service.agreedAt(1L, ConsentType.AI_MEMORY))
    }
}
