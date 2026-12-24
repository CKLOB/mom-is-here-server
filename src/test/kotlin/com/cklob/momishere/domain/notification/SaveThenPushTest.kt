package com.cklob.momishere.domain.notification

import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import org.mockito.Mockito.mock
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class SaveThenPushTest {
    private val pushed = LinkedBlockingQueue<Pair<TxState, Thread>>()
    private val notifications =
        mock(NotificationService::class.java) {
            if (it.method.name == "sendPush") pushed += currentTxState() to Thread.currentThread()
            null
        }
    private val template = TransactionTemplate(InMemoryTransactionManager())
    private val push = PushMessage(emptyMap(), "엄빠", "본문", emptyMap())

    @Test
    fun `부른 쪽 트랜잭션이 있으면 그 커밋이 끝난 뒤 연결을 잡지 않고 보낸다`() {
        template.execute {
            template.saveThenPush(notifications) { Unit to listOf(push) }
            assertNull(pushed.poll(50, TimeUnit.MILLISECONDS))
        }

        val (state, thread) = requireNotNull(pushed.poll(5, TimeUnit.SECONDS))
        assertEquals(TxState.NONE, state)
        // 커밋한 스레드는 뒷정리가 끝날 때까지 DB 연결을 잡고 있다.
        assertNotEquals(Thread.currentThread(), thread)
    }

    @Test
    fun `부른 쪽 트랜잭션이 되돌아가면 보내지 않는다`() {
        assertFailsWith<IllegalStateException> {
            template.execute {
                template.saveThenPush(notifications) { Unit to listOf(push) }
                error("boom")
            }
        }

        assertNull(pushed.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `부른 쪽 트랜잭션이 없으면 저장한 뒤 바로 보낸다`() {
        template.saveThenPush(notifications) { Unit to listOf(push) }

        assertEquals(TxState.NONE to Thread.currentThread(), pushed.poll())
    }
}
