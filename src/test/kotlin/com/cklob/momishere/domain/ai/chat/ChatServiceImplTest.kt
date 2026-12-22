package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleResDto
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.ai.clone.CloneProfileItem
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.FindUsableProfileReqDto
import com.cklob.momishere.domain.ai.clone.ProfileCategory
import com.cklob.momishere.domain.ai.persona.AiPersonaIdReqDto
import com.cklob.momishere.domain.ai.persona.AiPersonaPromptData
import com.cklob.momishere.domain.ai.persona.AiPersonaService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.ArgumentCaptor
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatServiceImplTest {
    private val conversationRepository = mock(AiConversationRepository::class.java)
    private val messageRepository = mock(AiMessageRepository::class.java)
    private val styleService = mock(AiStyleService::class.java)
    private val cloneService = mock(CloneService::class.java)
    private val aiPersonaService = mock(AiPersonaService::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }
    private val transactionTemplate = mock(TransactionTemplate::class.java)
    private val chatProperties = ChatProperties(retentionDays = 90)

    private val service =
        ChatServiceImpl(
            aiConversationRepository = conversationRepository,
            aiMessageRepository = messageRepository,
            aiStyleService = styleService,
            cloneService = cloneService,
            aiPersonaService = aiPersonaService,
            connectService = connectService,
            memberService = memberService,
            aiServiceClient = AiServiceClient(RestClient.builder(), AiServiceProperties()),
            transactionTemplate = transactionTemplate,
            chatProperties = chatProperties,
        )

    @Test
    fun `대화 목록을 90일 보관 기간 기준으로 최근 활동 순으로 조회하고 다음 커서를 계산한다`() {
        val t3 = Instant.parse("2026-12-18T03:00:00Z")
        val t2 = Instant.parse("2026-12-18T02:00:00Z")
        val t1 = Instant.parse("2026-12-18T01:00:00Z")
        val rows =
            listOf(
                AiConversation(
                    memberId = 1L,
                    title = "김치 국물",
                    lastMessagePreview = "찬물로 먼저 헹구세요",
                    lastMessageAt = t3,
                    cloneId = 7L,
                    id = 30L,
                ),
                AiConversation(
                    memberId = 1L,
                    title = "수건 삶기",
                    lastMessagePreview = "과탄산소다를 넣어 보세요",
                    lastMessageAt = t2,
                    cloneId = null,
                    id = 20L,
                ),
                AiConversation(
                    memberId = 1L,
                    title = "오래된 대화",
                    lastMessagePreview = "미리보기",
                    lastMessageAt = t1,
                    cloneId = null,
                    id = 10L,
                ),
            )
        val beforeCall = Instant.now().minus(90, ChronoUnit.DAYS)
        given(conversationRepository.findRecentByMemberId(anyLong(), anyInstant(), anyPageable())).willReturn(rows)
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, 7L))).willReturn(
            listOf(CloneProfileItem(id = 1, category = ProfileCategory.ADVICE, summary = "요약", quote = "찬물로 헹궈", questionNo = 1)),
        )

        val res = service.listConversations(ListConversationsReqDto(memberId = 1L, cursor = null, size = 2))
        val afterCall = Instant.now().minus(90, ChronoUnit.DAYS)

        assertEquals(listOf(30L, 20L), res.items.map { it.conversationId })
        assertEquals(7L, res.items[0].cloneId)
        assertNull(res.items[1].cloneId)
        assertTrue(res.hasNext)
        assertEquals(encodeConversationCursor(t2, 20L), res.nextCursor)

        val cutoffCaptor = ArgumentCaptor.forClass(Instant::class.java)
        val pageableCaptor = ArgumentCaptor.forClass(Pageable::class.java)
        verify(conversationRepository).findRecentByMemberId(
            eqLong(1L),
            captureInstant(cutoffCaptor),
            capturePageable(pageableCaptor),
        )
        assertTrue(!cutoffCaptor.value.isBefore(beforeCall) && !cutoffCaptor.value.isAfter(afterCall))
        assertEquals(PageRequest.of(0, 3), pageableCaptor.value)
    }

    @Test
    fun `커서 이후 마지막 페이지면 hasNext가 false이고 nextCursor가 null이다`() {
        val cursorTime = Instant.parse("2026-12-18T02:00:00Z")
        val cursor = encodeConversationCursor(cursorTime, 20L)
        val t1 = Instant.parse("2026-12-18T01:00:00Z")
        val rows =
            listOf(
                AiConversation(
                    memberId = 1L,
                    title = "마지막 대화",
                    lastMessagePreview = "답변입니다",
                    lastMessageAt = t1,
                    cloneId = null,
                    id = 10L,
                ),
            )
        given(
            conversationRepository.findRecentByMemberIdBeforeCursor(
                anyLong(),
                anyInstant(),
                anyInstant(),
                anyLong(),
                anyPageable(),
            ),
        ).willReturn(rows)

        val res = service.listConversations(ListConversationsReqDto(memberId = 1L, cursor = cursor, size = 2))

        assertEquals(listOf(10L), res.items.map { it.conversationId })
        assertFalse(res.hasNext)
        assertNull(res.nextCursor)
    }

    @Test
    fun `클론이 해제되거나 동의가 철회된 대화는 목록에서 cloneId를 null로 내린다`() {
        val now = Instant.parse("2026-12-18T03:00:00Z")
        val rows =
            listOf(
                AiConversation(
                    memberId = 1L,
                    title = "철회된 클론 대화",
                    lastMessagePreview = "답변",
                    lastMessageAt = now,
                    cloneId = 9L,
                    id = 50L,
                ),
                AiConversation(
                    memberId = 1L,
                    title = "활성 클론 대화",
                    lastMessagePreview = "답변",
                    lastMessageAt = now.minusSeconds(10),
                    cloneId = 7L,
                    id = 40L,
                ),
            )
        given(conversationRepository.findRecentByMemberId(anyLong(), anyInstant(), anyPageable())).willReturn(rows)
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, 9L))).willReturn(emptyList())
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, 7L))).willReturn(
            listOf(CloneProfileItem(id = 1, category = ProfileCategory.ADVICE, summary = "요약", quote = "인용", questionNo = 1)),
        )

        val res = service.listConversations(ListConversationsReqDto(memberId = 1L, cursor = null, size = 20))

        assertNull(res.items[0].cloneId)
        assertEquals(7L, res.items[1].cloneId)
    }

    @Test
    fun `통화 이력은 보관 기간 안의 같은 상대 대화에서 사용자 발화만 오래된 것부터 준다`() {
        val beforeCall = Instant.now().minus(90, ChronoUnit.DAYS)
        val cutoffCaptor = ArgumentCaptor.forClass(Instant::class.java)
        given(conversationRepository.findLatestWithClone(eqLong(1L), eqNullableLong(7L), captureInstant(cutoffCaptor)))
            .willReturn(AiConversation(memberId = 1L, cloneId = 7L, id = 30L))
        given(messageRepository.findTop20ByConversationIdOrderByIdDesc(30L)).willReturn(
            listOf(
                message(ChatRole.ASSISTANT, "일곱 답변 2", 7L),
                message(ChatRole.USER, "일곱 질문 2"),
                message(ChatRole.ASSISTANT, "철회된 클론 답변", 9L),
                message(ChatRole.USER, "철회된 클론에게 한 질문"),
                message(ChatRole.ASSISTANT, "기본 AI 답변", null),
                message(ChatRole.USER, "기본 AI에게 한 질문"),
                message(ChatRole.ASSISTANT, "일곱 답변 1", 7L),
                message(ChatRole.USER, "일곱 질문 1"),
            ),
        )

        val history = service.findCallHistory(FindCallHistoryReqDto(memberId = 1L, cloneId = 7L))

        assertEquals(listOf("일곱 질문 1", "일곱 질문 2"), history.map { it.content })
        assertTrue(history.all { it.role == ChatTurn.Role.USER })
        assertFalse(cutoffCaptor.value.isBefore(beforeCall))
        assertFalse(cutoffCaptor.value.isAfter(Instant.now().minus(90, ChronoUnit.DAYS)))
    }

    @Test
    fun `통화 이력은 같은 상대의 대화가 없으면 메시지를 조회하지 않고 비운다`() {
        assertEquals(emptyList(), service.findCallHistory(FindCallHistoryReqDto(memberId = 1L, cloneId = null)))

        verify(messageRepository, never()).findTop20ByConversationIdOrderByIdDesc(anyLong())
    }

    @Test
    fun `본인 대화를 삭제하면 메시지와 대화를 함께 지운다`() {
        val conversation = AiConversation(memberId = 1L, title = "질문", lastMessagePreview = "답변", id = 15L)
        given(conversationRepository.findByIdAndMemberId(15L, 1L)).willReturn(conversation)

        service.deleteConversation(DeleteConversationReqDto(memberId = 1L, conversationId = 15L))

        verify(messageRepository).deleteAllByConversationId(15L)
        verify(conversationRepository).delete(conversation)
    }

    @Test
    fun `존재하지 않거나 다른 회원의 대화를 삭제하려 하면 404다`() {
        given(conversationRepository.findByIdAndMemberId(99L, 1L)).willReturn(null)

        val ex =
            assertFailsWith<ExpectedException> {
                service.deleteConversation(DeleteConversationReqDto(memberId = 1L, conversationId = 99L))
            }

        assertEquals(HttpStatus.NOT_FOUND, ex.status)
        verify(messageRepository, never()).deleteAllByConversationId(anyLong())
        verify(conversationRepository, never()).delete(anyConversation())
    }

    @Test
    fun `이어 질문으로 활동을 기록하면 기존 제목은 유지하고 마지막 메시지와 활동 시각을 갱신한다`() {
        val firstAt = Instant.parse("2026-12-17T00:00:00Z")
        val secondAt = Instant.parse("2026-12-18T00:00:00Z")
        val conversation =
            AiConversation(
                memberId = 1L,
                title = "첫 질문 제목",
                lastMessagePreview = "첫 답변",
                lastMessageAt = firstAt,
                cloneId = 7L,
                id = 1L,
            )

        conversation.recordActivity(
            questionTitle = "두 번째 질문",
            lastMessagePreview = "두 번째 답변",
            lastMessageAt = secondAt,
            cloneId = null,
        )

        assertEquals("첫 질문 제목", conversation.title)
        assertEquals("두 번째 답변", conversation.lastMessagePreview)
        assertEquals(secondAt, conversation.lastMessageAt)
        assertNull(conversation.cloneId)
    }

    @Test
    fun `본인 소유가 아닌 personaId로 채팅을 보내면 404다`() {
        given(aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(memberId = 1L, personaId = 99L)))
            .willThrow(ExpectedException("페르소나를 찾을 수 없습니다.", HttpStatus.NOT_FOUND))

        val ex =
            assertFailsWith<ExpectedException> {
                service.send(SendChatQuestionReqDto(memberId = 1L, conversationId = null, question = "안녕", personaId = 99L))
            }

        assertEquals(HttpStatus.NOT_FOUND, ex.status)
    }

    @Test
    fun `personaId가 있고 tonePreset이 설정되어 있으면 customPersona와 해당 말투를 AI 요청에 실어 보낸다`() {
        val sseBody = "event: delta\ndata: {\"text\":\"밥 먹었니?\"}\n\nevent: done\ndata: {\"sources\":[],\"taskCandidates\":[]}\n\n"
        val (server, baseUrl, capturedBody) = startFakeAiChatServer(sseBody)
        try {
            given(aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(memberId = 1L, personaId = 5L))).willReturn(
                AiPersonaPromptData(
                    name = "우리 엄마",
                    relationLabel = "엄마",
                    traits = "밥 챙겨 먹으라고 한다",
                    tonePreset = AiStyle.CHEERFUL,
                ),
            )
            given(connectService.listConnections(1L)).willReturn(emptyList())
            given(conversationRepository.save(anyConversation())).willReturn(
                AiConversation(memberId = 1L, title = "안녕", lastMessagePreview = "밥 먹었니?", id = 10L),
            )
            given(messageRepository.save(any(AiMessage::class.java))).willAnswer { invocation ->
                val msg = invocation.getArgument<AiMessage>(0)
                AiMessage(
                    conversationId = msg.conversationId,
                    role = msg.role,
                    content = msg.content,
                    sources = msg.sources,
                    familySources = msg.familySources,
                    cloneId = msg.cloneId,
                    suggestedTasks = msg.suggestedTasks,
                    askParent = msg.askParent,
                    createdAt = msg.createdAt,
                    id = 100L,
                )
            }
            val chatServiceWithFakeAi = chatServiceWithFakeAi(baseUrl)

            val res =
                chatServiceWithFakeAi.send(
                    SendChatQuestionReqDto(memberId = 1L, conversationId = null, question = "안녕", personaId = 5L),
                )

            assertEquals("밥 먹었니?", res.content)
            verify(styleService, never()).get(GetAiStyleReqDto(1L))
            val json =
                com.cklob.momishere.global.ai.client.infrastructure.Serializer.jacksonObjectMapper
                    .readTree(capturedBody.toString())
            assertEquals("cheerful", json.path("style").asText())
            assertEquals("우리 엄마", json.path("customPersona").path("name").asText())
            assertEquals("엄마", json.path("customPersona").path("relationLabel").asText())
            assertEquals("밥 챙겨 먹으라고 한다", json.path("customPersona").path("traits").asText())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `persona의 tonePreset이 null이면 회원 기본 말투를 사용한다`() {
        val sseBody = "event: delta\ndata: {\"text\":\"네\"}\n\nevent: done\ndata: {\"sources\":[],\"taskCandidates\":[]}\n\n"
        val (server, baseUrl, capturedBody) = startFakeAiChatServer(sseBody)
        try {
            given(aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(memberId = 1L, personaId = 6L))).willReturn(
                AiPersonaPromptData(name = "할머니", relationLabel = "할머니", traits = null, tonePreset = null),
            )
            given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(style = AiStyle.PRACTICAL, label = "실용형"))
            given(connectService.listConnections(1L)).willReturn(emptyList())
            given(conversationRepository.save(anyConversation())).willReturn(
                AiConversation(memberId = 1L, title = "질문", lastMessagePreview = "네", id = 11L),
            )
            given(messageRepository.save(any(AiMessage::class.java))).willAnswer { invocation ->
                val msg = invocation.getArgument<AiMessage>(0)
                AiMessage(conversationId = msg.conversationId, role = msg.role, content = msg.content, id = 101L)
            }
            val chatServiceWithFakeAi = chatServiceWithFakeAi(baseUrl)

            chatServiceWithFakeAi.send(SendChatQuestionReqDto(memberId = 1L, conversationId = null, question = "질문", personaId = 6L))

            val json =
                com.cklob.momishere.global.ai.client.infrastructure.Serializer.jacksonObjectMapper
                    .readTree(capturedBody.toString())
            assertEquals("practical", json.path("style").asText())
            assertEquals("ko", json.path("language").asText())
            assertEquals("할머니", json.path("customPersona").path("name").asText())
            assertEquals("할머니", json.path("customPersona").path("relationLabel").asText())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `채팅 AI 요청 본문에 회원 language를 소문자로 포함한다`() {
        val sseBody = "event: delta\ndata: {\"text\":\"Hi\"}\n\nevent: done\ndata: {\"sources\":[],\"taskCandidates\":[]}\n\n"
        val (server, baseUrl, capturedBody) = startFakeAiChatServer(sseBody)
        try {
            given(memberService.findLanguage(1L)).willReturn(MemberLanguage.EN)
            given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(style = AiStyle.GENTLE, label = "다정형"))
            given(connectService.listConnections(1L)).willReturn(emptyList())
            given(conversationRepository.save(anyConversation())).willReturn(
                AiConversation(memberId = 1L, title = "Hello", lastMessagePreview = "Hi", id = 12L),
            )
            given(messageRepository.save(any(AiMessage::class.java))).willAnswer { invocation ->
                val msg = invocation.getArgument<AiMessage>(0)
                AiMessage(conversationId = msg.conversationId, role = msg.role, content = msg.content, id = 102L)
            }
            val chatServiceWithFakeAi = chatServiceWithFakeAi(baseUrl)

            chatServiceWithFakeAi.send(SendChatQuestionReqDto(memberId = 1L, conversationId = null, question = "Hello"))

            val json =
                com.cklob.momishere.global.ai.client.infrastructure.Serializer.jacksonObjectMapper
                    .readTree(capturedBody.toString())
            assertEquals("en", json.path("language").asText())
        } finally {
            server.stop(0)
        }
    }

    private fun startFakeAiChatServer(sseBody: String): Triple<com.sun.net.httpserver.HttpServer, String, StringBuilder> {
        val capturedBody = StringBuilder()
        val server =
            com.sun.net.httpserver.HttpServer
                .create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat") { exchange ->
            capturedBody.append(exchange.requestBody.bufferedReader().readText())
            val bytes = sseBody.toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        return Triple(server, "http://127.0.0.1:${server.address.port}", capturedBody)
    }

    private fun chatServiceWithFakeAi(baseUrl: String): ChatServiceImpl {
        val tx =
            object : TransactionTemplate() {
                override fun <T> execute(action: org.springframework.transaction.support.TransactionCallback<T>): T? =
                    action.doInTransaction(mock(org.springframework.transaction.TransactionStatus::class.java))
            }
        return ChatServiceImpl(
            aiConversationRepository = conversationRepository,
            aiMessageRepository = messageRepository,
            aiStyleService = styleService,
            cloneService = cloneService,
            aiPersonaService = aiPersonaService,
            connectService = connectService,
            memberService = memberService,
            aiServiceClient =
                AiServiceClient(
                    RestClient.builder(),
                    AiServiceProperties(baseUrl = baseUrl, serviceToken = "token"),
                ),
            transactionTemplate = tx,
            chatProperties = chatProperties,
        )
    }

    private fun eqLong(value: Long): Long {
        org.mockito.Mockito.eq(value)
        return value
    }

    private fun eqNullableLong(value: Long?): Long? {
        org.mockito.Mockito.eq(value)
        return value
    }

    private fun message(
        role: ChatRole,
        content: String,
        cloneId: Long? = null,
    ) = AiMessage(conversationId = 30L, role = role, content = content, cloneId = cloneId)

    private fun anyInstant(): Instant {
        any(Instant::class.java)
        return Instant.EPOCH
    }

    private fun anyPageable(): Pageable {
        any(Pageable::class.java)
        return PageRequest.of(0, 1)
    }

    private fun anyConversation(): AiConversation {
        any(AiConversation::class.java)
        return AiConversation(memberId = 0L)
    }

    private fun captureInstant(captor: ArgumentCaptor<Instant>): Instant {
        captor.capture()
        return Instant.EPOCH
    }

    private fun capturePageable(captor: ArgumentCaptor<Pageable>): Pageable {
        captor.capture()
        return PageRequest.of(0, 1)
    }
}
