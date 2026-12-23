package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.chat.AiConversationListResDto
import com.cklob.momishere.domain.ai.chat.ChatMessageResDto
import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.chat.DeleteConversationReqDto
import com.cklob.momishere.domain.ai.chat.FindAiAnswerReqDto
import com.cklob.momishere.domain.ai.chat.FindCallHistoryReqDto
import com.cklob.momishere.domain.ai.chat.ListConversationsReqDto
import com.cklob.momishere.domain.ai.chat.QueryChatMessagesReqDto
import com.cklob.momishere.domain.ai.chat.SendChatQuestionReqDto
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceCloneSupportTest {
    private val today = LocalDate.of(2026, 12, 9)

    @Test
    fun `만 19세 생일 당일부터 성인이다`() {
        assertTrue(isAdult(LocalDate.of(2007, 12, 9), today))
    }

    @Test
    fun `만 19세 생일 하루 전은 성인이 아니다`() {
        assertFalse(isAdult(LocalDate.of(2007, 12, 10), today))
    }

    @Test
    fun `성인이 아니면 음색 등록을 403으로 막는다`() {
        val e = assertFailsWith<ExpectedException> { requireAdult(LocalDate.of(2010, 1, 1), today) }

        assertEquals(HttpStatus.FORBIDDEN, e.status)
    }

    @Test
    fun `본인 목소리 확인에 체크하지 않으면 400으로 막는다`() {
        val e = assertFailsWith<ExpectedException> { requireSelfVoiceConfirmed(false) }

        assertEquals(HttpStatus.BAD_REQUEST, e.status)
    }

    @Test
    fun `동의가 유지된 음색이 있으면 등록한 음색을 쓴다`() {
        assertEquals(VoiceSource.CLONED, resolveVoiceSource(isSelfOrConnected = true, hasClone = true, ownerAgreed = true))
    }

    @Test
    fun `제공자가 동의를 철회했으면 기본 음성으로 전환한다`() {
        assertEquals(VoiceSource.DEFAULT, resolveVoiceSource(isSelfOrConnected = true, hasClone = true, ownerAgreed = false))
    }

    @Test
    fun `등록한 음색이 없으면 기본 음성으로 전환한다`() {
        assertEquals(VoiceSource.DEFAULT, resolveVoiceSource(isSelfOrConnected = true, hasClone = false, ownerAgreed = true))
    }

    @Test
    fun `본인도 연결된 사람도 아니면 다른 사람 음색을 쓸 수 없다`() {
        val e =
            assertFailsWith<ExpectedException> {
                resolveVoiceSource(isSelfOrConnected = false, hasClone = true, ownerAgreed = true)
            }

        assertEquals(HttpStatus.FORBIDDEN, e.status)
    }

    @Test
    fun `등록한 음색으로는 자유 텍스트를 읽지 않는다`() {
        val e =
            assertFailsWith<ExpectedException> {
                resolveSpeechText(VoiceSource.CLONED, requesterId = 1, text = "아무 말", aiMessageId = null, chatService = chat)
            }

        assertEquals(HttpStatus.FORBIDDEN, e.status)
    }

    @Test
    fun `등록한 음색으로는 요청자가 받은 AI 답변을 읽는다`() {
        assertEquals("밥은 먹었니?", resolveSpeechText(VoiceSource.CLONED, requesterId = 1, text = null, aiMessageId = 10, chatService = chat))
    }

    @Test
    fun `다른 사람이 받은 AI 답변은 404로 막는다`() {
        val e =
            assertFailsWith<ExpectedException> {
                resolveSpeechText(VoiceSource.CLONED, requesterId = 2, text = null, aiMessageId = 10, chatService = chat)
            }

        assertEquals(HttpStatus.NOT_FOUND, e.status)
    }

    @Test
    fun `기본 음성은 자유 텍스트를 읽는다`() {
        assertEquals("안녕", resolveSpeechText(VoiceSource.DEFAULT, requesterId = 2, text = " 안녕 ", aiMessageId = null, chatService = chat))
    }

    @Test
    fun `text와 aiMessageId 중 하나만 보내야 한다`() {
        val both =
            assertFailsWith<ExpectedException> {
                resolveSpeechText(VoiceSource.DEFAULT, requesterId = 1, text = "안녕", aiMessageId = 10, chatService = chat)
            }
        val neither =
            assertFailsWith<ExpectedException> {
                resolveSpeechText(VoiceSource.DEFAULT, requesterId = 1, text = " ", aiMessageId = null, chatService = chat)
            }

        assertEquals(HttpStatus.BAD_REQUEST, both.status)
        assertEquals(HttpStatus.BAD_REQUEST, neither.status)
    }

    @Test
    fun `읽을 문장이 길이 상한을 넘으면 422로 막는다`() {
        val longChat =
            object : ChatService by chat {
                override fun findAiAnswer(reqDto: FindAiAnswerReqDto) = "가".repeat(MAX_SPEECH_CHARS + 1)
            }

        val e =
            assertFailsWith<ExpectedException> {
                resolveSpeechText(VoiceSource.CLONED, requesterId = 1, text = null, aiMessageId = 10, chatService = longChat)
            }

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
    }

    private val limits = VoiceCloneRateLimitProperties(perRequesterDaily = 3, perOwnerDaily = 5)

    @Test
    fun `요청자와 소유자 모두 한도 아래면 복제 음성 합성을 허용한다`() {
        requireWithinCloneSynthesisLimit(requesterCount = 2, ownerCount = 4, limits = limits)
    }

    @Test
    fun `요청자가 하루 한도에 닿으면 429로 막는다`() {
        val e = assertFailsWith<ExpectedException> { requireWithinCloneSynthesisLimit(requesterCount = 3, ownerCount = 0, limits = limits) }

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, e.status)
    }

    @Test
    fun `소유자 음색이 하루 한도에 닿으면 다른 요청자도 429로 막는다`() {
        val e = assertFailsWith<ExpectedException> { requireWithinCloneSynthesisLimit(requesterCount = 0, ownerCount = 5, limits = limits) }

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, e.status)
    }

    // 회원 1이 받은 AI 답변 10번만 있는 대화 저장소. 실제 구현처럼 다른 사람의 답변은 404다.
    private val chat =
        object : ChatService {
            override fun findAiAnswer(reqDto: FindAiAnswerReqDto): String {
                if (reqDto.memberId == 1L && reqDto.messageId == 10L) return "밥은 먹었니?"
                throw ExpectedException("AI 답변을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
            }

            override fun findShareableAiAnswer(reqDto: FindAiAnswerReqDto): String? = throw UnsupportedOperationException()

            override fun send(reqDto: SendChatQuestionReqDto): ChatMessageResDto = throw UnsupportedOperationException()

            override fun listConversations(reqDto: ListConversationsReqDto): AiConversationListResDto =
                throw UnsupportedOperationException()

            override fun deleteConversation(reqDto: DeleteConversationReqDto): Unit = throw UnsupportedOperationException()

            override fun queryMessages(reqDto: QueryChatMessagesReqDto): List<ChatMessageResDto> = throw UnsupportedOperationException()

            override fun findCallHistory(
                reqDto: FindCallHistoryReqDto,
                familyItemIds: MutableSet<Long>,
            ): List<ChatTurn> = throw UnsupportedOperationException()
        }
}
