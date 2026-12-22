package com.cklob.momishere.global

import org.springframework.aop.framework.ProxyFactory
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionManager
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource
import org.springframework.transaction.interceptor.TransactionInterceptor
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import org.springframework.transaction.support.TransactionSynchronizationManager

enum class TxState { NONE, READ_ONLY, WRITABLE }

fun currentTxState(): TxState =
    when {
        !TransactionSynchronizationManager.isActualTransactionActive() -> TxState.NONE
        TransactionSynchronizationManager.isCurrentTransactionReadOnly() -> TxState.READ_ONLY
        else -> TxState.WRITABLE
    }

/** DB 없이 전파 규칙(참여·중단·재개)만 실제 Spring과 똑같이 따르는 트랜잭션 매니저. */
class InMemoryTransactionManager : AbstractPlatformTransactionManager() {
    private var active = false

    override fun doGetTransaction(): Any = this

    override fun isExistingTransaction(transaction: Any): Boolean = active

    override fun doBegin(
        transaction: Any,
        definition: TransactionDefinition,
    ) {
        active = true
    }

    override fun doSuspend(transaction: Any): Any {
        active = false
        return this
    }

    override fun doResume(
        transaction: Any?,
        suspendedResources: Any,
    ) {
        active = true
    }

    override fun doCommit(status: DefaultTransactionStatus) = Unit

    override fun doRollback(status: DefaultTransactionStatus) = Unit

    override fun doSetRollbackOnly(status: DefaultTransactionStatus) = Unit

    override fun doCleanupAfterCompletion(transaction: Any) {
        active = false
    }
}

/** 운영과 같이 `@Transactional`을 해석하는 Spring 프록시로 감싼다. */
inline fun <reified T : Any> transactionalProxy(
    target: T,
    transactionManager: InMemoryTransactionManager,
): T =
    ProxyFactory(target)
        .apply { addAdvice(TransactionInterceptor(transactionManager as TransactionManager, AnnotationTransactionAttributeSource())) }
        .proxy as T
