package com.cklob.momishere.domain.consent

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
                transactionTemplate = TransactionTemplate(transactionManager),
            ),
            transactionManager,
        )

    @Test
    fun `철회하면 DB 정리는 같은 트랜잭션에서, 외부 정리는 커밋 뒤 트랜잭션 밖에서 알린다`() {
        service.updateConsent(1L, ConsentType.VOICE_CLONE, agreed = false)

        assertEquals(
            listOf(
                "save" to TxState.WRITABLE,
                "ConsentRevokedEvent" to TxState.WRITABLE,
                "ConsentRevocationCommittedEvent" to TxState.NONE,
            ),
            calls,
        )
    }

    @Test
    fun `동의하면 철회 이벤트를 발행하지 않는다`() {
        service.updateConsent(1L, ConsentType.VOICE_CLONE, agreed = true)

        assertEquals(listOf("save" to TxState.WRITABLE), calls)
    }
}
