package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.chat.FindAiAnswerReqDto
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.Platform
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.springframework.http.HttpStatus
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import java.util.Optional
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ParentQuestionServiceImplTest {
    private val parentQuestionRepository = mock(ParentQuestionRepository::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val chatService = mock(ChatService::class.java)
    private val familyRecipeService = mock(FamilyRecipeService::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }
    private val service =
        ParentQuestionServiceImpl(
            parentQuestionRepository = parentQuestionRepository,
            connectService = connectService,
            chatService = chatService,
            familyRecipeService = familyRecipeService,
            notificationService = notificationService,
            memberService = memberService,
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
        )

    @Test
    fun `받은 질문 목록에서 연결된 자녀는 표시 이름을 내려주고 연결이 끊긴 자녀는 null이다`() {
        given(connectService.listConnections(2L))
            .willReturn(
                listOf(
                    ConnectionResDto(
                        id = 1L,
                        counterpartMemberId = 1L,
                        relationType = RelationType.PARENT,
                        canShareDaily = false,
                        parentMemberId = 2L,
                        displayName = "민지",
                    ),
                ),
            )
        given(parentQuestionRepository.findAllByParentMemberIdOrderByIdDesc(2L))
            .willReturn(
                listOf(
                    ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "된장찌개 간 맞추는 법?", aiAnswer = null, id = 10L),
                    ParentQuestion(askerMemberId = 9L, parentMemberId = 2L, question = "예전 질문", aiAnswer = null, id = 11L),
                ),
            )

        val questions = service.listReceived(2L)

        assertEquals(2, questions.size)
        assertEquals("민지", questions[0].displayName)
        assertNull(questions[1].displayName)
    }

    @Test
    fun `보낸 질문 목록에서 연결된 부모는 표시 이름을 내려주고 연결이 끊긴 부모는 null이다`() {
        given(connectService.listConnections(1L))
            .willReturn(
                listOf(
                    ConnectionResDto(
                        id = 1L,
                        counterpartMemberId = 2L,
                        relationType = RelationType.PARENT,
                        canShareDaily = true,
                        parentMemberId = 2L,
                        displayName = "김영희",
                    ),
                ),
            )
        given(parentQuestionRepository.findAllByAskerMemberIdOrderByIdDesc(1L))
            .willReturn(
                listOf(
                    ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "세탁기 코스?", aiAnswer = null, id = 10L),
                    ParentQuestion(askerMemberId = 1L, parentMemberId = 3L, question = "끊긴 부모 질문", aiAnswer = null, id = 11L),
                ),
            )

        val questions = service.listSent(1L)

        assertEquals(2, questions.size)
        assertEquals("김영희", questions[0].displayName)
        assertNull(questions[1].displayName)
    }

    @Test
    fun `질문 단건 조회 시 연결이 끊긴 상대의 표시 이름은 노출하지 않는다`() {
        given(parentQuestionRepository.findById(10L))
            .willReturn(Optional.of(ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "질문", aiAnswer = null, id = 10L)))
        given(connectService.listConnections(1L)).willReturn(emptyList())

        val question = service.get(1L, 10L)

        assertNull(question.displayName)
    }

    @Test
    fun `질문한 사람은 답변이 달리기 전에 질문을 지울 수 있다`() {
        val question = ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "질문", id = 10L)
        given(parentQuestionRepository.findLockedById(10L)).willReturn(question)

        service.delete(1L, 10L)

        verify(parentQuestionRepository).delete(question)
    }

    @Test
    fun `답변이 달린 질문과 남의 질문은 지울 수 없다`() {
        val answered = ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "질문", parentAnswer = "답", id = 10L)
        val waiting = ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "질문", id = 11L)
        given(parentQuestionRepository.findLockedById(10L)).willReturn(answered)
        given(parentQuestionRepository.findLockedById(11L)).willReturn(waiting)

        fun status(
            memberId: Long,
            questionId: Long,
        ) = assertFailsWith<ExpectedException> { service.delete(memberId, questionId) }.status

        assertEquals(HttpStatus.CONFLICT, status(1L, 10L))
        // 질문받은 부모와 다른 회원에게는 답변 여부도 알려 주지 않는다
        assertEquals(List(4) { HttpStatus.NOT_FOUND }, listOf(status(2L, 10L), status(2L, 11L), status(3L, 11L), status(1L, 99L)))
        verify(parentQuestionRepository, never()).delete(any(ParentQuestion::class.java))
    }

    @Test
    fun `먼저 지워진 질문에는 답할 수 없고 알리지 않는다`() {
        given(parentQuestionRepository.findLockedById(10L)).willReturn(null)

        val e = assertFailsWith<ExpectedException> { service.answer(2L, 10L, AnswerParentQuestionReqDto(answer = "국간장")) }

        assertEquals(HttpStatus.NOT_FOUND, e.status)
        verifyNoInteractions(notificationService, familyRecipeService)
    }

    @Test
    fun `질문과 답변은 알림 이력을 같은 쓰기 트랜잭션에서 저장하고 푸시는 커밋 뒤 트랜잭션 밖에서 보낸다`() {
        val calls = mutableListOf<Pair<String, TxState>>()
        val transactionManager = InMemoryTransactionManager()
        val proxied = askableService(calls, transactionManager, transactionManager)

        proxied.ask(1L, AskParentReqDto(parentMemberId = 2L, question = "간 맞추는 법?"))
        proxied.answer(2L, 10L, AnswerParentQuestionReqDto(answer = "국간장"))

        val expected = listOf("saveNotice" to TxState.WRITABLE, "sendPush" to TxState.NONE)
        assertEquals(expected + expected, calls)
    }

    @Test
    fun `부른 쪽 트랜잭션이 있으면 함께 저장하고 그 커밋이 끝난 뒤에 푸시하며 되돌아가면 보내지 않는다`() {
        val calls = CopyOnWriteArrayList<Pair<String, TxState>>()
        val transactionManager = InMemoryTransactionManager()
        val proxied = askableService(calls, transactionManager, transactionManager)
        val caller = TransactionTemplate(transactionManager)

        assertFailsWith<IllegalStateException> {
            caller.execute {
                proxied.ask(1L, AskParentReqDto(parentMemberId = 2L, question = "간 맞추는 법?"))
                error("boom")
            }
        }
        caller.execute {
            proxied.answer(2L, 10L, AnswerParentQuestionReqDto(answer = "국간장"))
            Thread.sleep(50)
            assertEquals(listOf("saveNotice", "saveNotice"), calls.map { it.first })
        }

        val deadline = System.nanoTime() + 5_000_000_000
        while (calls.size < 3 && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals("sendPush" to TxState.NONE, calls.last())
        assertEquals(3, calls.size)
    }

    @Test
    fun `부모에게 보내는 AI 답변은 가족에게 보여도 되는 것만 붙인다`() {
        val transactionManager = InMemoryTransactionManager()

        askableService(mutableListOf(), transactionManager, transactionManager)
            .ask(1L, AskParentReqDto(parentMemberId = 2L, question = "간 맞추는 법?", aiMessageId = 5L))

        verify(chatService).findShareableAiAnswer(FindAiAnswerReqDto(memberId = 1L, messageId = 5L))
        verifyNoMoreInteractions(chatService)
    }

    @Test
    fun `질문 커밋이 실패하면 푸시를 보내지 않는다`() {
        val calls = mutableListOf<Pair<String, TxState>>()
        val broken =
            mock(PlatformTransactionManager::class.java) {
                when (it.method.name) {
                    "getTransaction" -> SimpleTransactionStatus()
                    "commit" -> throw TransactionSystemException("commit failed")
                    else -> null
                }
            }

        assertFailsWith<TransactionSystemException> {
            askableService(calls, InMemoryTransactionManager(), broken)
                .ask(1L, AskParentReqDto(parentMemberId = 2L, question = "간 맞추는 법?"))
        }

        assertEquals(listOf("saveNotice"), calls.map { it.first })
    }

    private fun askableService(
        calls: MutableList<Pair<String, TxState>>,
        transactionManager: InMemoryTransactionManager,
        saveTransactionManager: PlatformTransactionManager,
    ): ParentQuestionService {
        val question = ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "간 맞추는 법?", id = 10L)
        val questions =
            mock(ParentQuestionRepository::class.java) {
                when (it.method.name) {
                    "save" -> question
                    "findLockedById" -> question
                    else -> null
                }
            }
        val notifications =
            mock(NotificationService::class.java) {
                calls += it.method.name to currentTxState()
                if (it.method.name == "saveNotice") PushMessage(mapOf("t" to Platform.IOS), "엄빠", "질문", emptyMap()) else null
            }
        listOf(1L to 2L, 2L to 1L).forEach { (me, other) ->
            given(connectService.listConnections(me)).willReturn(
                listOf(
                    ConnectionResDto(
                        id = 1L,
                        counterpartMemberId = other,
                        relationType = RelationType.PARENT,
                        canShareDaily = true,
                        parentMemberId = 2L,
                        displayName = "가족",
                    ),
                ),
            )
        }
        return transactionalProxy<ParentQuestionService>(
            ParentQuestionServiceImpl(
                parentQuestionRepository = questions,
                connectService = connectService,
                chatService = chatService,
                familyRecipeService = familyRecipeService,
                notificationService = notifications,
                memberService = memberService,
                transactionTemplate = TransactionTemplate(saveTransactionManager),
            ),
            transactionManager,
        )
    }
}
