package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleResDto
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.ai.action.AiActionService
import com.cklob.momishere.domain.ai.clone.CloneProfileItem
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.FindUsableProfileReqDto
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.ai.clone.ProfileCategory
import com.cklob.momishere.domain.ai.clone.UsableClone
import com.cklob.momishere.domain.ai.context.LifeContextService
import com.cklob.momishere.domain.ai.memory.MemoryService
import com.cklob.momishere.domain.ai.persona.AiPersonaIdReqDto
import com.cklob.momishere.domain.ai.persona.AiPersonaPromptData
import com.cklob.momishere.domain.ai.persona.AiPersonaResDto
import com.cklob.momishere.domain.ai.persona.AiPersonaService
import com.cklob.momishere.domain.ai.wakeup.WakeUpProposalService
import com.cklob.momishere.domain.ai.websearch.WebSearchService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.consent.ConsentResDto
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.ai.client.infrastructure.Serializer
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.ai.client.models.LifeContext
import com.cklob.momishere.global.ai.client.models.LifeLookup
import com.cklob.momishere.global.ai.client.models.LifeRecipe
import com.cklob.momishere.global.ai.client.models.MemoryFact
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import org.mockito.ArgumentCaptor
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyList
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Optional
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
    private val lifeContextService = mock(LifeContextService::class.java)
    private val memoryService = mock(MemoryService::class.java)
    private val webSearchService = mock(WebSearchService::class.java)
    private val consentService = mock(ConsentService::class.java)
    private val familyRecipeService = mock(FamilyRecipeService::class.java)
    private val aiActionService =
        mock(AiActionService::class.java).apply {
            given(refresh(anyLong(), anyList())).willAnswer { it.getArgument(1) }
        }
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
            lifeContextService = lifeContextService,
            memoryService = memoryService,
            webSearchService = webSearchService,
            consentService = consentService,
            familyRecipeService = familyRecipeService,
            aiActionService = aiActionService,
            wakeUpProposalService = mock(WakeUpProposalService::class.java),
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
    fun `통화 이력은 보관 기간 안의 같은 상대 대화에서 오래된 것부터 주고 상대를 모르는 옛 답변은 뺀다`() {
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
    fun `통화 이력은 이번 통화와 같은 상대가 한 답변만 줄여서 함께 준다`() {
        given(conversationRepository.findLatestWithClone(eqLong(1L), eqNullableLong(null), anyInstant()))
            .willReturn(AiConversation(memberId = 1L, id = 30L))
        given(messageRepository.findTop20ByConversationIdOrderByIdDesc(30L)).willReturn(
            listOf(
                message(ChatRole.ASSISTANT, "삭제된 클론 답변", counterpart = "CLONE:7"),
                message(ChatRole.USER, "질문 3"),
                message(ChatRole.ASSISTANT, "페르소나 답변", counterpart = "PERSONA:5"),
                message(ChatRole.USER, "질문 2"),
                message(ChatRole.ASSISTANT, "가".repeat(400), counterpart = "DEFAULT"),
                message(ChatRole.USER, "질문 1"),
            ),
        )

        val default = service.findCallHistory(FindCallHistoryReqDto(memberId = 1L, cloneId = null))
        val persona = service.findCallHistory(FindCallHistoryReqDto(memberId = 1L, cloneId = null, personaId = 5L))

        assertEquals(listOf("질문 1", "가".repeat(300), "질문 2", "질문 3"), default.map { it.content })
        assertEquals(ChatTurn.Role.ASSISTANT, default[1].role)
        assertEquals(listOf("질문 1", "질문 2", "페르소나 답변", "질문 3"), persona.map { it.content })
    }

    @Test
    fun `페르소나가 클론과 함께 한 답변은 클론이 삭제돼 cloneId가 null이 돼도 이어받지 않는다`() {
        // 클론을 삭제하면 ON DELETE SET NULL로 메시지와 대화의 cloneId만 null이 된다.
        given(conversationRepository.findLatestWithClone(eqLong(1L), eqNullableLong(null), anyInstant()))
            .willReturn(AiConversation(memberId = 1L, id = 30L))
        given(messageRepository.findTop20ByConversationIdOrderByIdDesc(30L)).willReturn(
            listOf(
                message(ChatRole.ASSISTANT, "페르소나만 쓴 답변", counterpart = toCounterpart(null, 5L)),
                message(ChatRole.USER, "질문 2"),
                message(ChatRole.ASSISTANT, "클론 부모의 말이 든 답변", counterpart = toCounterpart(7L, 5L)),
                message(ChatRole.USER, "질문 1"),
            ),
        )

        val history = service.findCallHistory(FindCallHistoryReqDto(memberId = 1L, cloneId = null, personaId = 5L))

        assertEquals(listOf("질문 1", "질문 2", "페르소나만 쓴 답변"), history.map { it.content })
    }

    @Test
    fun `상대 값은 가장 긴 ID도 열에 들어가고 다른 상대의 말이 섞인 답변은 같은 상대로 보지 않는다`() {
        assertEquals("PERSONA:5/CLONE:7", toCounterpart(7L, 5L))
        assertTrue((MIXED_PREFIX + toCounterpart(Long.MAX_VALUE, Long.MAX_VALUE)).length <= 60)

        val default = message(ChatRole.ASSISTANT, "a", counterpart = "DEFAULT")
        assertTrue(isSoleCounterpart(listOf(default, message(ChatRole.USER, "q")), "DEFAULT"))
        assertFalse(isSoleCounterpart(listOf(default, message(ChatRole.ASSISTANT, "b", counterpart = "CLONE:7")), "DEFAULT"))
        assertFalse(isSoleCounterpart(listOf(message(ChatRole.ASSISTANT, "옛 답변")), "DEFAULT"))
        assertFalse(isSoleCounterpart(listOf(message(ChatRole.ASSISTANT, "섞인 답변", counterpart = "MIXED/DEFAULT")), "DEFAULT"))
    }

    @Test
    fun `생활 정보를 AI에 보내고 그걸 보고 만든 답변은 가족에게 보내지 않는다`() {
        val sseBody = "event: delta\ndata: {\"text\":\"우유 사야지\"}\n\nevent: done\ndata: {\"sources\":[],\"taskCandidates\":[]}\n\n"
        val (server, baseUrl, capturedBody) = startFakeAiChatServer(sseBody)
        try {
            given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(style = AiStyle.GENTLE, label = "다정형"))
            given(connectService.listConnections(1L)).willReturn(emptyList())
            given(
                lifeContextService.build(1L, null, "뭐 사야 해?"),
            ).willReturn(LifeContext(calendarConnected = false, shopping = listOf("우유 2개")))
            given(conversationRepository.save(anyConversation())).willReturn(AiConversation(memberId = 1L, id = 12L))
            val saved = mutableListOf<AiMessage>()
            given(messageRepository.save(any(AiMessage::class.java))).willAnswer { invocation ->
                val msg = invocation.getArgument<AiMessage>(0)
                saved += msg
                AiMessage(conversationId = 12L, role = msg.role, content = msg.content, id = 102L)
            }

            chatServiceWithFakeAi(baseUrl).send(SendChatQuestionReqDto(memberId = 1L, conversationId = null, question = "뭐 사야 해?"))

            val life = Serializer.jacksonObjectMapper.readTree(capturedBody.toString()).path("lifeContext")
            assertEquals("우유 2개", life.path("shopping")[0].asText())
            assertFalse(life.path("calendarConnected").asBoolean(true))
            assertFalse(life.has("events"))
            val answer = saved.last()
            assertEquals("DEFAULT", answer.counterpart)
            assertTrue(answer.personal)
            given(messageRepository.findById(102L)).willReturn(Optional.of(answer))
            given(conversationRepository.existsByIdAndMemberId(12L, 1L)).willReturn(true)
            assertNull(service.findShareableAiAnswer(FindAiAnswerReqDto(memberId = 1L, messageId = 102L)))
            assertEquals("우유 사야지", service.findAiAnswer(FindAiAnswerReqDto(memberId = 1L, messageId = 102L)))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `기억에 동의한 회원만 기억할 사실을 부탁하고 답변을 저장한 뒤 넘긴다`() {
        val memories = "[{\"kind\":\"HOME_TYPE\",\"value\":\"원룸\"},{\"kind\":null}]"
        val sseBody = "event: delta\ndata: {\"text\":\"그래\"}\n\nevent: done\ndata: {\"sources\":[],\"memories\":$memories}\n\n"
        val (server, baseUrl, capturedBody) = startFakeAiChatServer(sseBody)
        try {
            given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(style = AiStyle.GENTLE, label = "다정형"))
            given(connectService.listConnections(1L)).willReturn(emptyList())
            given(lifeContextService.build(1L, null, "나 원룸에 살아")).willReturn(LifeContext())
            given(conversationRepository.save(anyConversation())).willReturn(AiConversation(memberId = 1L, id = 12L))
            given(messageRepository.save(any(AiMessage::class.java))).willReturn(message(ChatRole.ASSISTANT, "그래", id = 102L))
            val req = SendChatQuestionReqDto(memberId = 1L, conversationId = null, question = "나 원룸에 살아")

            chatServiceWithFakeAi(baseUrl).send(req)
            assertFalse(Serializer.jacksonObjectMapper.readTree(capturedBody.toString()).has("remember"))
            verify(memoryService, never()).remember(eqLong(1L), anyInstant(), anyList())

            capturedBody.clear()
            given(memoryService.isActive(1L)).willReturn(true)
            chatServiceWithFakeAi(baseUrl).send(req)
            assertTrue(
                Serializer.jacksonObjectMapper
                    .readTree(capturedBody.toString())
                    .path("remember")
                    .asBoolean(),
            )
            verify(memoryService).remember(eqLong(1L), anyInstant(), eqFacts(listOf(MemoryFact("HOME_TYPE", "원룸"), MemoryFact("", ""))))
        } finally {
            server.stop(0)
        }
    }

    private val searchDay = LocalDate.of(2026, 12, 24)
    private val webDone = """{"sources":[{"title":"남산서울타워","url":"https://tower.example.com"}],"searched":true}"""
    private val webSource = ChatSource("남산서울타워", "", "https://tower.example.com", origin = SourceOrigin.WEB)

    /** 남산타워를 물어본 요청 본문과 저장한 답변, 앱에 준 답변. */
    private fun askTower(done: String): Triple<JsonNode, AiMessage, ChatMessageResDto> {
        val (server, baseUrl, capturedBody) =
            startFakeAiChatServer(
                "event: delta\ndata: {\"text\":\"11시까지\"}\n\nevent: done\ndata: $done\n\n",
            )
        try {
            given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(style = AiStyle.GENTLE, label = "다정형"))
            given(conversationRepository.save(anyConversation())).willReturn(AiConversation(memberId = 1L, id = 12L))
            val saved = mutableListOf<AiMessage>()
            given(messageRepository.save(any(AiMessage::class.java))).willAnswer { invocation ->
                invocation.getArgument<AiMessage>(0).let {
                    saved += it
                    AiMessage(conversationId = 12L, role = it.role, content = it.content, sources = it.sources, id = 102L)
                }
            }
            val req = SendChatQuestionReqDto(memberId = 1L, conversationId = null, question = "남산타워 몇 시까지 해?")
            val res = chatServiceWithFakeAi(baseUrl).send(req)
            return Triple(strictJson.readTree(capturedBody.toString()), saved.last(), res)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `찾을 수 있는 회원의 질문에만 canSearch를 넣고 출처를 답변과 함께 저장해 준다`() {
        given(webSearchService.reserve(1L)).willReturn(searchDay)

        val (body, saved, res) = askTower(webDone)

        assertTrue(body.path("canSearch").asBoolean())
        assertEquals(listOf(webSource), saved.sources)
        assertEquals(listOf(webSource), res.sources)
        verify(webSearchService, never()).release(1L, searchDay)
    }

    @Test
    fun `찾을 수 없는 회원이면 요청에 canSearch가 없고 AI가 출처를 줘도 저장하지 않는다`() {
        val (body, saved, res) = askTower(webDone)

        assertFalse(body.has("canSearch"))
        assertEquals(emptyList(), saved.sources)
        assertEquals(emptyList(), res.sources)
    }

    @Test
    fun `AI가 찾지 않은 답변이면 센 횟수를 돌려주고 찾았으면 출처가 없어도 센다`() {
        given(webSearchService.reserve(1L)).willReturn(searchDay)

        askTower("""{"sources":[],"searched":true}""")
        verify(webSearchService, never()).release(1L, searchDay)

        askTower("""{"sources":[]}""")
        verify(webSearchService).release(1L, searchDay)
    }

    @Test
    fun `답변을 받지 못하면 찾았는지 몰라 센 횟수를 돌려주지 않는다`() {
        given(webSearchService.reserve(1L)).willReturn(searchDay)

        assertFailsWith<ExpectedException> { askTower("not json") }

        verify(webSearchService, never()).release(1L, searchDay)
    }

    @Test
    fun `다른 회원의 대화에 물으면 횟수를 세지 않고 404다`() {
        val req = SendChatQuestionReqDto(memberId = 2L, conversationId = 12L, question = "남산타워 몇 시까지 해?")

        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.send(req) }.status)
        verifyNoInteractions(webSearchService)
    }

    @Test
    fun `앞 질문까지 넘겨 찾은 기록을 AI에 한 번만 보내고 찾지 못한 답변도 가족에게 보내지 않는다`() {
        val sseBody = "event: delta\ndata: {\"text\":\"찾지 못했어\"}\n\nevent: done\ndata: {\"sources\":[],\"taskCandidates\":[]}\n\n"
        val (server, baseUrl, capturedBody) = startFakeAiChatServer(sseBody)
        try {
            given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(style = AiStyle.GENTLE, label = "다정형"))
            given(connectService.listConnections(1L)).willReturn(emptyList())
            given(conversationRepository.existsByIdAndMemberId(12L, 1L)).willReturn(true)
            given(conversationRepository.findByIdAndMemberId(12L, 1L)).willReturn(AiConversation(memberId = 1L, id = 12L))
            given(conversationRepository.save(anyConversation())).willReturn(AiConversation(memberId = 1L, id = 12L))
            given(messageRepository.findTop20ByConversationIdOrderByIdDesc(12L)).willReturn(
                listOf(message(ChatRole.ASSISTANT, "글쎄", counterpart = "DEFAULT"), message(ChatRole.USER, "휴지 얼마나 남았지?")),
            )
            val recipe = LifeRecipe(title = "김치찌개", steps = listOf("끓인다"))
            given(lifeContextService.build(1L, null, "그거 언제 샀지?", "휴지 얼마나 남았지?"))
                .willReturn(LifeContext(lookup = LifeLookup(purchases = emptyList(), recipes = listOf(recipe))))
            val saved = mutableListOf<AiMessage>()
            given(messageRepository.save(any(AiMessage::class.java))).willAnswer { invocation ->
                invocation.getArgument<AiMessage>(0).let {
                    saved += it
                    AiMessage(conversationId = 12L, role = it.role, content = it.content, id = 103L)
                }
            }

            chatServiceWithFakeAi(baseUrl).send(SendChatQuestionReqDto(memberId = 1L, conversationId = 12L, question = "그거 언제 샀지?"))

            // 본문이 JSON 하나다. AI를 두 번 불렀으면 뒤에 글이 남아 읽지 못한다.
            val lookup = strictJson.readTree(capturedBody.toString()).path("lifeContext").path("lookup")
            assertTrue(lookup.path("purchases").isArray && lookup.path("purchases").isEmpty)
            assertFalse(lookup.has("events"))
            assertTrue(saved.last().personal)
            assertEquals(listOf(ChatSource("김치찌개", "가족 레시피", "", origin = SourceOrigin.FAMILY)), saved.last().sources)
        } finally {
            server.stop(0)
        }
    }

    private val strictJson = Serializer.jacksonObjectMapper.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)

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
            personaId = null,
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
        verify(conversationRepository, never()).save(anyConversation())
    }

    @Test
    fun `새 대화에 personaId를 저장하고 답변에도 준다`() {
        givenOwnPersonas(5L)

        val sent = sendAndCaptureConversation(existing = null, personaId = 5L)

        assertEquals(5L, sent.conversation.personaId)
        assertEquals(5L, sent.answer.personaId)
    }

    @Test
    fun `대화 중간에 상대가 바뀌면 대화의 personaId는 마지막으로 답한 상대를 따른다`() {
        givenOwnPersonas(5L, 6L)
        val existing = AiConversation(memberId = 1L, title = "제목", personaId = 5L, id = 30L)

        assertEquals(6L, sendAndCaptureConversation(existing, personaId = 6L).conversation.personaId)
        assertNull(sendAndCaptureConversation(existing, personaId = null).conversation.personaId)
    }

    @Test
    fun `AI가 답하는 동안 페르소나를 지웠으면 답변은 저장하고 personaId는 null로 둔다`() {
        givenOwnPersonas(6L)

        val sent = sendAndCaptureConversation(existing = null, personaId = 5L)

        assertEquals("응", sent.answer.content)
        assertNull(sent.conversation.personaId)
        assertNull(sent.answer.personaId)
    }

    @Test
    fun `대화 목록과 메시지 목록에 대화의 personaId를 주고 클론 동의가 철회돼도 그대로 준다`() {
        val conversation = AiConversation(memberId = 1L, cloneId = 7L, personaId = 5L, id = 30L)
        val before = AiConversation(memberId = 1L, id = 20L)
        given(conversationRepository.findRecentByMemberId(anyLong(), anyInstant(), anyPageable())).willReturn(listOf(conversation, before))
        given(conversationRepository.findByIdAndMemberId(30L, 1L)).willReturn(conversation)
        given(conversationRepository.findByIdAndMemberId(20L, 1L)).willReturn(before)
        val messages = listOf(message(ChatRole.USER, "질문"), message(ChatRole.ASSISTANT, "답변", counterpart = "PERSONA:5/CLONE:7"))
        given(messageRepository.findAllByConversationIdOrderByIdAsc(30L)).willReturn(messages)
        given(messageRepository.findAllByConversationIdOrderByIdAsc(20L)).willReturn(messages)
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, 7L))).willReturn(emptyList())

        val items = service.listConversations(ListConversationsReqDto(memberId = 1L)).items

        assertEquals(listOf(5L, null), items.map { it.personaId })
        assertNull(items[0].cloneId)
        assertEquals(listOf<Long?>(5L, 5L), service.queryMessages(QueryChatMessagesReqDto(1L, 30L)).map { it.personaId })
        assertEquals(listOf<Long?>(null, null), service.queryMessages(QueryChatMessagesReqDto(1L, 20L)).map { it.personaId })
    }

    @Test
    fun `다른 회원의 대화는 메시지를 읽지 않고 404다`() {
        val ex = assertFailsWith<ExpectedException> { service.queryMessages(QueryChatMessagesReqDto(memberId = 2L, conversationId = 30L)) }

        assertEquals(HttpStatus.NOT_FOUND, ex.status)
        verify(messageRepository, never()).findAllByConversationIdOrderByIdAsc(anyLong())
    }

    private class SentConversation(
        val conversation: AiConversation,
        val answer: ChatMessageResDto,
    )

    private fun givenOwnPersonas(vararg ids: Long) {
        given(aiPersonaService.list(1L)).willReturn(
            ids.map { AiPersonaResDto(it, "할머니", "할머니", null, null, false, Instant.EPOCH, Instant.EPOCH) },
        )
    }

    /** 페르소나는 질문할 때는 있었다고 본다. 저장할 때 남아 있는지는 [givenOwnPersonas]가 정한다. */
    private fun sendAndCaptureConversation(
        existing: AiConversation?,
        personaId: Long?,
    ): SentConversation {
        val (server, baseUrl) = startFakeAiChatServer("event: delta\ndata: {\"text\":\"응\"}\n\nevent: done\ndata: {\"sources\":[]}\n\n")
        try {
            given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(style = AiStyle.GENTLE, label = "다정형"))
            personaId?.let {
                given(aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(memberId = 1L, personaId = it)))
                    .willReturn(AiPersonaPromptData(name = "할머니", relationLabel = "할머니", traits = null, tonePreset = null))
            }
            given(conversationRepository.existsByIdAndMemberId(30L, 1L)).willReturn(existing != null)
            given(conversationRepository.findByIdAndMemberId(30L, 1L)).willReturn(existing)
            val saved = mutableListOf<AiConversation>()
            given(conversationRepository.save(anyConversation())).willAnswer { invocation ->
                invocation.getArgument<AiConversation>(0).let {
                    saved += it
                    AiConversation(memberId = it.memberId, personaId = it.personaId, id = 30L)
                }
            }
            given(messageRepository.save(any(AiMessage::class.java))).willAnswer { invocation ->
                invocation.getArgument<AiMessage>(0).let { message(it.role, it.content, id = 102L) }
            }
            val answer =
                chatServiceWithFakeAi(baseUrl).send(
                    SendChatQuestionReqDto(memberId = 1L, conversationId = existing?.id, question = "질문", personaId = personaId),
                )
            return SentConversation(saved.single(), answer)
        } finally {
            server.stop(0)
        }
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

    @Test
    fun `더는 쓸 수 없는 클론의 답변은 AI에 보내는 이력에서만 빼고 앱에는 그대로 보여 준다`() {
        val messages =
            listOf(
                message(ChatRole.USER, "질문 1"),
                message(ChatRole.ASSISTANT, "클론 답변", cloneId = 7L, counterpart = "CLONE:7"),
                message(ChatRole.USER, "질문 2"),
                message(ChatRole.ASSISTANT, "페르소나와 클론 답변", cloneId = 7L, counterpart = "PERSONA:5/CLONE:7"),
                message(ChatRole.USER, "질문 3"),
                message(ChatRole.ASSISTANT, "기본 답변", counterpart = "DEFAULT"),
            )
        given(messageRepository.findAllByConversationIdOrderByIdAsc(30L)).willReturn(messages)
        givenUsableClone(7L)
        assertEquals(messages.map { it.content }, sendAndCaptureHistory(messages).contents)

        // 동의 철회, 해제, 연결 끊기, 삭제는 모두 CloneService가 빈 프로필로 알린다.
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, 7L))).willReturn(emptyList())
        val sent = sendAndCaptureHistory(messages)

        assertEquals(listOf("질문 1", "질문 2", "질문 3", "기본 답변"), sent.contents)
        // 뺀 답변은 새 답변에 섞이지 않으므로 통화도 새 답변을 이어받을 수 있다.
        assertEquals("DEFAULT", sent.savedAnswer.counterpart)
        assertEquals(messages.map { it.content }, service.queryMessages(QueryChatMessagesReqDto(1L, 30L)).map { it.content })
    }

    @Test
    fun `바로 앞 클론 답변을 이력에서 빼도 앞 질문은 기록을 찾는 데 넘긴다`() {
        val sent =
            sendAndCaptureHistory(
                listOf(
                    message(ChatRole.USER, "우유 있어?"),
                    message(ChatRole.ASSISTANT, "기본 답변", counterpart = "DEFAULT"),
                    message(ChatRole.USER, "휴지 얼마나 남았지?"),
                    message(ChatRole.ASSISTANT, "삭제된 클론 답변", counterpart = "CLONE:7"),
                ),
            )

        assertEquals(listOf("우유 있어?", "기본 답변", "휴지 얼마나 남았지?"), sent.contents)
        verify(lifeContextService).build(1L, null, "이어서", "휴지 얼마나 남았지?")
    }

    @Test
    fun `클론이 삭제돼 cloneId가 null이 된 답변도 AI에 보내는 이력에서 뺀다`() {
        val sent =
            sendAndCaptureHistory(
                listOf(
                    message(ChatRole.USER, "질문 1"),
                    message(ChatRole.ASSISTANT, "삭제된 클론 답변", counterpart = "CLONE:7"),
                    message(ChatRole.USER, "질문 2"),
                    message(ChatRole.ASSISTANT, "페르소나와 삭제된 클론 답변", counterpart = "PERSONA:5/CLONE:7"),
                    message(ChatRole.USER, "질문 3"),
                    message(ChatRole.ASSISTANT, "페르소나 답변", counterpart = "PERSONA:5"),
                ),
            )

        assertEquals(listOf("질문 1", "질문 2", "질문 3", "페르소나 답변"), sent.contents)
    }

    @Test
    fun `클론의 말이 섞였을 수 있는 답변은 섞인 클론 답변이 최근 20개 밖에 있어도 함께 뺀다`() {
        givenCloneConsentHistory()
        val filler =
            (1..10).flatMap {
                listOf(message(ChatRole.USER, "질문 $it"), message(ChatRole.ASSISTANT, "섞인 답변 $it", counterpart = "MIXED/DEFAULT"))
            }

        fun sentAnswers(cloneId: Long?) =
            sendAndCaptureHistory(
                listOf(message(ChatRole.USER, "첫 질문"), message(ChatRole.ASSISTANT, "클론 답변", cloneId, "CLONE:7")) + filler,
            ).contents.filter { "답변" in it }

        givenUsableClone(7L)
        assertEquals((1..10).map { "섞인 답변 $it" }, sentAnswers(cloneId = 7L))
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, 7L))).willReturn(emptyList())
        assertEquals(emptyList(), sentAnswers(cloneId = 7L))
        assertEquals(emptyList(), sentAnswers(cloneId = null))
    }

    @Test
    fun `상대를 모르는 옛 답변은 클론에 동의한 적 없는 회원의 것만 AI에 보낸다`() {
        givenUsableClone(8L)
        val old =
            listOf(
                message(ChatRole.USER, "옛 질문 1"),
                message(ChatRole.ASSISTANT, "기본이거나 삭제된 클론 답변"),
                message(ChatRole.USER, "옛 질문 2"),
                message(ChatRole.ASSISTANT, "앞 답변이 섞인 답변", cloneId = 8L),
                message(ChatRole.USER, "질문 3"),
                message(ChatRole.ASSISTANT, "새 답변", counterpart = "DEFAULT"),
            )

        assertEquals(old.map { it.content }, sendAndCaptureHistory(old).contents)
        givenCloneConsentHistory()
        assertEquals(listOf("옛 질문 1", "옛 질문 2", "질문 3", "새 답변"), sendAndCaptureHistory(old).contents)
    }

    @Test
    fun `다른 회원의 대화에 이어 물으면 그 대화를 읽지 않고 404다`() {
        given(conversationRepository.existsByIdAndMemberId(30L, 2L)).willReturn(false)

        val ex =
            assertFailsWith<ExpectedException> {
                service.send(SendChatQuestionReqDto(memberId = 2L, conversationId = 30L, question = "이어서"))
            }

        assertEquals(HttpStatus.NOT_FOUND, ex.status)
        org.mockito.Mockito.verifyNoInteractions(messageRepository)
    }

    private val recipeSource = ChatSource("김치찌개", "가족 레시피", "", origin = SourceOrigin.FAMILY)

    private fun question(
        id: Long,
        content: String,
    ) = AiMessage(conversationId = 30L, role = ChatRole.USER, content = content, id = id)

    private fun answer(
        id: Long,
        content: String,
        familyItemIds: List<Long>? = emptyList(),
        sources: List<ChatSource> = emptyList(),
    ) = AiMessage(
        conversationId = 30L,
        role = ChatRole.ASSISTANT,
        content = content,
        sources = sources,
        counterpart = "DEFAULT",
        familyItemIds = familyItemIds,
        id = id,
    )

    private fun givenUsableFamilyItems(vararg usable: Long) {
        given(familyRecipeService.findUsableIdsForAi(eqLong(1L), anyIds())).willAnswer { call ->
            call.getArgument<Collection<Long>>(1).filter { it in usable }.toSet()
        }
    }

    private fun givenUntrackedAnswers(messages: List<AiMessage>) {
        given(messageRepository.findAllByConversationIdAndRoleAndFamilyItemIdsIsNullOrderByIdAsc(30L, ChatRole.ASSISTANT)).willReturn(
            messages.filter { it.role == ChatRole.ASSISTANT && it.familyItemIds == null }.map { answer ->
                object : UntrackedAnswer {
                    override val id = requireNotNull(answer.id)
                    override val sources = answer.sources
                }
            },
        )
    }

    private fun callHistoryOf(messages: List<AiMessage>): List<String> {
        given(conversationRepository.findLatestWithClone(eqLong(1L), eqNullableLong(null), anyInstant()))
            .willReturn(AiConversation(memberId = 1L, id = 30L))
        given(messageRepository.findTop20ByConversationIdOrderByIdDesc(30L)).willReturn(messages.reversed().take(20))
        givenUntrackedAnswers(messages)
        return service.findCallHistory(FindCallHistoryReqDto(memberId = 1L, cloneId = null)).map { it.content }
    }

    @Test
    fun `지금 쓸 수 없는 가족 팁과 레시피로 만든 답변은 채팅과 통화 이력에서 빼고 앱에는 그대로 보여 준다`() {
        val messages =
            listOf(
                question(1L, "찌개 끓이는 법"),
                answer(2L, "부모의 레시피로 한 답변", listOf(70L), listOf(recipeSource)),
                question(3L, "두부는?"),
                answer(4L, "앞 레시피와 팁이 섞인 답변", listOf(70L, 71L)),
                question(5L, "수건은?"),
                answer(6L, "다른 팁으로 한 답변", listOf(71L)),
                question(7L, "안녕"),
                answer(8L, "가족 지식 없는 답변"),
            )
        given(conversationRepository.existsByIdAndMemberId(30L, 1L)).willReturn(true)
        given(messageRepository.findAllByConversationIdOrderByIdAsc(30L)).willReturn(messages)
        givenUsableFamilyItems(70L, 71L)
        val all = messages.map { it.content }
        assertEquals(all, sendAndCaptureHistory(messages).contents)
        assertEquals(all, callHistoryOf(messages))

        givenUsableFamilyItems(71L)
        val kept = all - listOf("부모의 레시피로 한 답변", "앞 레시피와 팁이 섞인 답변")
        assertEquals(kept, sendAndCaptureHistory(messages).contents)
        assertEquals(kept, callHistoryOf(messages))
        val shown = service.queryMessages(QueryChatMessagesReqDto(1L, 30L))
        assertEquals(all, shown.map { it.content })
        assertEquals(listOf(recipeSource), shown[1].sources)
    }

    @Test
    fun `답변에는 AI가 찾은 것과 서버가 넘긴 레시피와 이어받은 답변의 근거 ID를 함께 남긴다`() {
        givenUsableFamilyItems(71L)
        given(lifeContextService.build(1L, null, "이어서", "수건은?")).willAnswer { call ->
            call.getArgument<MutableSet<Long>>(4) += 72L
            // 늘 넣는 제목만으로는 근거로 보지 않는다.
            LifeContext(recipes = listOf("잡채"), lookup = LifeLookup(recipes = listOf(LifeRecipe(title = "김밥"))))
        }

        val saved =
            sendAndCaptureHistory(
                listOf(
                    question(1L, "찌개는?"),
                    answer(2L, "뺀 답변", listOf(70L)),
                    question(3L, "수건은?"),
                    answer(4L, "이어받은 답변", listOf(71L)),
                ),
                doneSources =
                    """[{"origin":"family","id":"73","kind":"tip","title":"팁"},{"origin":"family","id":"이상함","kind":"tip","title":"팁2"}]""",
            ).savedAnswer

        // 읽을 수 없는 ID는 없는 글(0)로 남겨 다음 이력에서 뺀다.
        assertEquals(setOf(71L, 72L, 73L, 0L), saved.familyItemIds?.toSet())
        assertEquals(
            emptyList(),
            sendAndCaptureHistory(listOf(question(1L, "찌개는?"), answer(2L, "뺀 답변", listOf(70L)))).savedAnswer.familyItemIds,
        )
    }

    @Test
    fun `통화가 이어받은 답변의 근거 ID만 알려 준다`() {
        givenUsableFamilyItems(71L, 72L)
        val messages =
            listOf(
                question(1L, "찌개는?"),
                answer(2L, "뺀 답변", listOf(70L, 71L)),
                question(3L, "수건은?"),
                answer(4L, "이어받은 답변", listOf(72L)),
                question(5L, "안녕"),
                answer(6L, "근거 없는 옛 답변", null),
            )
        callHistoryOf(messages)
        val familyItemIds = mutableSetOf<Long>()

        service.findCallHistory(FindCallHistoryReqDto(memberId = 1L, cloneId = null), familyItemIds)

        assertEquals(setOf(72L), familyItemIds)
    }

    @Test
    fun `근거 ID가 없던 옛 답변은 가족 출처가 있는 것과 그 뒤의 것을 이력에서 뺀다`() {
        givenUsableFamilyItems(70L)
        val filler = (1..10L).flatMap { listOf(question(it * 2 + 3, "질문 $it"), answer(it * 2 + 4, "섞인 답변 $it", null)) }
        val old =
            listOf(
                question(1L, "첫 질문"),
                answer(2L, "가족 지식 없는 옛 답변", null),
                question(3L, "찌개는?"),
                answer(4L, "누구의 레시피인지 모르는 답변", null, listOf(recipeSource)),
            )
        val new = listOf(question(30L, "새 질문"), answer(31L, "새 답변", listOf(70L)))

        assertEquals(listOf("첫 질문", "가족 지식 없는 옛 답변", "찌개는?", "새 질문", "새 답변"), sendAndCaptureHistory(old + new).contents)
        assertEquals(listOf("첫 질문", "가족 지식 없는 옛 답변", "찌개는?", "새 질문", "새 답변"), callHistoryOf(old + new))
        // 가족 출처가 있는 답변이 최근 20개 밖에 있어도 같다.
        assertEquals(emptyList(), sendAndCaptureHistory(old + filler).contents.filter { "답변" in it })
        assertEquals(emptyList(), callHistoryOf(old + filler).filter { "답변" in it })
    }

    private fun anyIds(): Collection<Long> {
        org.mockito.ArgumentMatchers.anyCollection<Long>()
        return emptyList()
    }

    @Test
    fun `기본 답변 뒤에 클론에게 받은 섞인 답변은 클론이 삭제되면 AI에 보내지 않는다`() {
        givenCloneConsentHistory()
        givenUsableClone(7L)
        val talk = Talk()
        talk.ask("기본 답변")
        assertEquals(listOf("기본 답변"), talk.ask("클론 답변", cloneId = 7L))
        assertEquals("MIXED/CLONE:7", talk.messages.last().counterpart)
        // 클론을 쓸 수 있으면 그대로 보낸다
        assertEquals(listOf("기본 답변", "클론 답변"), talk.ask("페르소나와 클론 답변", cloneId = 7L, personaId = 5L))
        assertEquals("MIXED/PERSONA:5/CLONE:7", talk.messages.last().counterpart)

        talk.deleteClone(7L)

        assertEquals(listOf("기본 답변"), talk.ask("새 답변"))
        assertEquals("DEFAULT", talk.messages.last().counterpart)
        assertEquals(listOf("기본 답변", "새 답변"), talk.ask("다음 답변"))
    }

    @Test
    fun `클론 답변을 이어받은 기본 답변은 클론을 쓸 수 있을 때만 AI에 보내고 통화는 이어받지 않는다`() {
        givenCloneConsentHistory()
        givenUsableClone(7L)
        val talk = Talk()
        talk.ask("기본 답변")
        talk.ask("클론 답변", cloneId = 7L)
        talk.ask("섞인 답변")
        assertEquals("MIXED/DEFAULT", talk.messages.last().counterpart)
        assertEquals(listOf("기본 답변", "클론 답변", "섞인 답변"), talk.sentAnswers())

        // 통화는 클론을 쓸 수 있어도 섞인 답변을 이어받지 않는다
        fun callAnswers(cloneId: Long?): List<String> {
            given(conversationRepository.findLatestWithClone(eqLong(1L), eqNullableLong(cloneId), anyInstant()))
                .willReturn(AiConversation(memberId = 1L, id = 30L))
            given(messageRepository.findTop20ByConversationIdOrderByIdDesc(30L)).willReturn(talk.messages.reversed())
            return service
                .findCallHistory(FindCallHistoryReqDto(memberId = 1L, cloneId = cloneId))
                .filter { it.role == ChatTurn.Role.ASSISTANT }
                .map { it.content }
        }
        assertEquals(listOf("기본 답변"), callAnswers(cloneId = null))
        assertEquals(emptyList(), callAnswers(cloneId = 7L))

        // 동의를 철회하면 cloneId는 남고, 삭제하면 null이 된다
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, 7L))).willReturn(emptyList())
        assertEquals(listOf("기본 답변"), talk.sentAnswers())
        talk.deleteClone(7L)
        assertEquals(listOf("기본 답변"), talk.sentAnswers())
        assertEquals(listOf("기본 답변"), callAnswers(cloneId = null))
    }

    @Test
    fun `페르소나와 기본 답변만 섞인 대화는 그대로 AI에 보낸다`() {
        givenCloneConsentHistory()
        val talk = Talk()
        talk.ask("기본 답변")
        talk.ask("페르소나 답변", personaId = 5L)
        assertEquals("MIXED/PERSONA:5", talk.messages.last().counterpart)
        talk.ask("다시 기본 답변")

        assertEquals(listOf("기본 답변", "페르소나 답변", "다시 기본 답변"), talk.sentAnswers())
    }

    /** 회원 1의 대화 30에서 [ask]로 실제 저장 값을 쌓아 가며 이어 묻는다. */
    private inner class Talk {
        var messages = emptyList<AiMessage>()

        /** 이번 요청으로 AI가 받은 지난 답변을 돌려주고, 받은 답변을 [answer]라는 본문으로 쌓는다. */
        fun ask(
            answer: String,
            cloneId: Long? = null,
            personaId: Long? = null,
        ): List<String> {
            val sent = sendAndCaptureHistory(messages, cloneId, personaId)
            messages = messages + message(ChatRole.USER, "질문") +
                message(ChatRole.ASSISTANT, answer, sent.savedAnswer.cloneId, sent.savedAnswer.counterpart)
            return sent.contents.filter { it != "질문" }
        }

        fun sentAnswers(): List<String> = sendAndCaptureHistory(messages).contents.filter { it != "질문" }

        /** 클론을 삭제하면 ON DELETE SET NULL로 메시지의 cloneId만 null이 된다. */
        fun deleteClone(cloneId: Long) {
            given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, cloneId))).willReturn(emptyList())
            given(cloneService.findUsableClone(FindUsableProfileReqDto(1L, cloneId))).willReturn(null)
            messages = messages.map { message(it.role, it.content, it.cloneId.takeIf { id -> id != cloneId }, it.counterpart) }
        }
    }

    private fun givenCloneConsentHistory() {
        given(consentService.listConsents(1L)).willReturn(
            listOf(ConsentResDto(consentType = ConsentType.CLONE, agreed = false, actedAt = Instant.EPOCH)),
        )
    }

    private class SentChat(
        val contents: List<String>,
        val savedAnswer: AiMessage,
        val familyId: String?,
    )

    private fun givenUsableClone(cloneId: Long) {
        val profile = listOf(CloneProfileItem(id = 1, category = ProfileCategory.ADVICE, summary = "요약", quote = "인용", questionNo = 1))
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, cloneId))).willReturn(profile)
        given(cloneService.findUsableClone(FindUsableProfileReqDto(1L, cloneId))).willReturn(UsableClone(2L, ParentLabel.MOM, profile))
    }

    /** 오래된 순 [messages]가 있는 회원 1의 대화 30에서 이어 묻고, AI가 받은 이력과 저장한 답변을 돌려준다. */
    private fun sendAndCaptureHistory(
        messages: List<AiMessage>,
        cloneId: Long? = null,
        personaId: Long? = null,
        doneSources: String = "[]",
        connections: List<ConnectionResDto> = emptyList(),
    ): SentChat {
        val sseBody =
            "event: delta\ndata: {\"text\":\"응\"}\n\nevent: done\ndata: {\"sources\":$doneSources,\"taskCandidates\":[]}\n\n"
        val (server, baseUrl, capturedBody) = startFakeAiChatServer(sseBody)
        try {
            val conversation = AiConversation(memberId = 1L, title = "제목", id = 30L)
            given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(style = AiStyle.GENTLE, label = "다정형"))
            personaId?.let {
                given(aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(memberId = 1L, personaId = it))).willReturn(
                    AiPersonaPromptData(name = "할머니", relationLabel = "할머니", traits = null, tonePreset = null),
                )
            }
            given(connectService.listConnections(1L)).willReturn(connections)
            given(conversationRepository.existsByIdAndMemberId(30L, 1L)).willReturn(true)
            given(conversationRepository.findByIdAndMemberId(30L, 1L)).willReturn(conversation)
            given(conversationRepository.save(anyConversation())).willReturn(conversation)
            given(messageRepository.findTop20ByConversationIdOrderByIdDesc(30L)).willReturn(messages.reversed().take(20))
            given(messageRepository.findAllByConversationIdAndRole(30L, ChatRole.ASSISTANT)).willReturn(
                messages.filter { it.role == ChatRole.ASSISTANT }.map { answer ->
                    object : AnswerOrigin {
                        override val cloneId = answer.cloneId
                        override val counterpart = answer.counterpart
                    }
                },
            )
            givenUntrackedAnswers(messages)
            val saved = mutableListOf<AiMessage>()
            given(messageRepository.save(any(AiMessage::class.java))).willAnswer { invocation ->
                val msg = invocation.getArgument<AiMessage>(0)
                saved += msg
                AiMessage(conversationId = 30L, role = msg.role, content = msg.content, id = 102L)
            }

            chatServiceWithFakeAi(baseUrl).send(
                SendChatQuestionReqDto(memberId = 1L, conversationId = 30L, question = "이어서", cloneId = cloneId, personaId = personaId),
            )

            val body = Serializer.jacksonObjectMapper.readTree(capturedBody.toString())
            return SentChat(
                body.path("history").map { it.path("content").asText() },
                saved.last(),
                body.path("familyId").asText(null),
            )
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
            lifeContextService = lifeContextService,
            memoryService = memoryService,
            webSearchService = webSearchService,
            consentService = consentService,
            familyRecipeService = familyRecipeService,
            aiActionService = aiActionService,
            wakeUpProposalService = mock(WakeUpProposalService::class.java),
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
        counterpart: String? = null,
        id: Long? = 1L,
    ) = AiMessage(conversationId = 30L, role = role, content = content, cloneId = cloneId, counterpart = counterpart, id = id)

    private fun eqFacts(value: List<MemoryFact>): List<MemoryFact> {
        org.mockito.Mockito.eq(value)
        return value
    }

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

    @Test
    fun `부모가 클론을 끄면 그 부모의 가족 지식을 찾지 않고 다음에 연결된 부모의 것을 찾는다`() {
        val connections =
            listOf(2L, 3L).map { ConnectionResDto(it, it, RelationType.PARENT, canShareDaily = true, parentMemberId = it) }

        assertEquals("2", sendAndCaptureHistory(emptyList(), cloneId = 7L, connections = connections).familyId)
        given(cloneService.findPausedParentIds(1L)).willReturn(setOf(2L))
        val paused = sendAndCaptureHistory(emptyList(), cloneId = 7L, connections = connections)
        assertEquals("3", paused.familyId)
        assertNull(paused.savedAnswer.cloneId)
        given(cloneService.findPausedParentIds(1L)).willReturn(setOf(2L, 3L))
        assertNull(sendAndCaptureHistory(emptyList(), cloneId = 7L, connections = connections).familyId)
    }
}
