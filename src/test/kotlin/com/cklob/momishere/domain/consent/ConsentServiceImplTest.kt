package com.cklob.momishere.domain.consent

import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletion
import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletionWorker
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.transactionalProxy
import org.mockito.Mockito.mock
import org.springframework.context.ApplicationEventPublisher
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.Test
import kotlin.test.assertEquals

class ConsentServiceImplTest {
    private val calls = mutableListOf<Pair<String, TxState>>()
    private val transactionManager = InMemoryTransactionManager()
    private val service =
        transactionalProxy<ConsentService>(
            ConsentServiceImpl(
                consentLogRepository =
                    mock(ConsentLogRepository::class.java) {
                        calls += it.method.name to currentTxState()
                        it.getArgument<Any>(0)
                    },
                eventPublisher = ApplicationEventPublisher { calls += it.javaClass.simpleName to currentTxState() },
                voiceDeletionWorker =
                    mock(VoiceDeletionWorker::class.java) {
                        calls += "voice.${it.method.name}" to currentTxState()
                        if (it.method.name == "enqueue") VoiceDeletion(providerVoiceId = "v") else null
                    },
                transactionTemplate = TransactionTemplate(transactionManager),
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
}
