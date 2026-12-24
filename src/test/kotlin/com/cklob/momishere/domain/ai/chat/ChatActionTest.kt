package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleResDto
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.ai.action.ActionCommand
import com.cklob.momishere.domain.ai.action.ActionKind
import com.cklob.momishere.domain.ai.action.ActionResult
import com.cklob.momishere.domain.ai.action.ActionStatus
import com.cklob.momishere.domain.ai.action.AiActionService
import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.action.DeviceCommand
import com.cklob.momishere.domain.ai.action.TalkState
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
import com.cklob.momishere.domain.ai.persona.AiPersonaService
import com.cklob.momishere.domain.ai.wakeup.WakeUpProposalService
import com.cklob.momishere.domain.ai.websearch.WebSearchService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.ai.client.models.LifeContext
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.http.HttpStatus
import org.springframework.test.util.ReflectionTestUtils
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val ME = 1L
private const val NO_COMMAND = """{"commands":[]}"""
private val MILK = ActionResult("ADD_SHOPPING", ActionStatus.DONE, "장보기에 '우유'를 추가했어요.", actionId = 101L, undoable = true)
private val ASK_MILK = ActionResult("DELETE_SHOPPING", ActionStatus.NEEDS_CONFIRM, "장보기에서 '우유'를 지울까요?", actionId = 102L)

/** 채팅에서 말로 시킨 일 (#276). AI 서비스는 가짜 HTTP 서버다. */
class ChatActionTest {
    private data class Executed(
        val memberId: Long,
        val requestKey: String,
        val commands: List<ActionCommand>,
        val capabilities: Set<DeviceCapability>?,
    )

    private val styleService = mock(AiStyleService::class.java)
    private val cloneService = mock(CloneService::class.java)
    private val personaService = mock(AiPersonaService::class.java)
    private val lifeContextService = mock(LifeContextService::class.java)
    private val actionService = mock(AiActionService::class.java)
    private val proposalService = mock(WakeUpProposalService::class.java)
    private val webSearchService = mock(WebSearchService::class.java)
    private val conversations = mock(AiConversationRepository::class.java)
    private val messageRepository = mock(AiMessageRepository::class.java)

    private val messages = mutableListOf<AiMessage>()
    private val executed = mutableListOf<Executed>()
    private var results = listOf(MILK)
    private val planBodies = CopyOnWriteArrayList<JsonNode>()
    private val chatBodies = CopyOnWriteArrayList<JsonNode>()
    private val planArrived = CountDownLatch(1)
    private var planReply: Pair<Int, String> = 200 to """{"commands":[{"kind":"ADD_SHOPPING","title":"우유","all":false}]}"""
    private var chatStatus = 200
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = Executors.newCachedThreadPool()
            createContext("/v1/actions/plan") { exchange ->
                planBodies.add(jacksonObjectMapper().readTree(exchange.requestBody))
                planArrived.countDown()
                exchange.reply(planReply.first, "application/json", planReply.second)
            }
            createContext("/v1/chat") { exchange ->
                chatBodies.add(jacksonObjectMapper().readTree(exchange.requestBody))
                val sse = "event: delta\ndata: {\"text\":\"답변\"}\n\nevent: done\ndata: {\"sources\":[],\"taskCandidates\":[]}\n\n"
                exchange.reply(chatStatus, "text/event-stream", if (chatStatus == 200) sse else "{}")
            }
            start()
        }
    private val service =
        ChatServiceImpl(
            aiConversationRepository = conversations,
            aiMessageRepository = messageRepository,
            aiStyleService = styleService,
            cloneService = cloneService,
            aiPersonaService = personaService,
            connectService = mock(ConnectService::class.java),
            memberService = mock(MemberService::class.java).apply { given(findLanguage(anyLong())).willReturn(MemberLanguage.KO) },
            lifeContextService = lifeContextService,
            memoryService = mock(MemoryService::class.java),
            webSearchService = webSearchService,
            consentService = mock(ConsentService::class.java),
            familyRecipeService = mock(FamilyRecipeService::class.java),
            aiActionService = actionService,
            wakeUpProposalService = proposalService,
            aiServiceClient =
                AiServiceClient(
                    RestClient.builder(),
                    AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "token"),
                ),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            chatProperties = ChatProperties(),
        )

    init {
        given(styleService.get(GetAiStyleReqDto(ME))).willReturn(AiStyleResDto(AiStyle.GENTLE, "다정형"))
        given(conversations.existsByIdAndMemberId(30L, ME)).willReturn(true)
        given(conversations.findByIdAndMemberId(30L, ME)).willReturn(AiConversation(memberId = ME, id = 30L))
        given(conversations.save(anyArg(AiConversation(memberId = ME)))).willReturn(AiConversation(memberId = ME, id = 30L))
        given(messageRepository.findTop20ByConversationIdOrderByIdDesc(30L)).willAnswer { messages.reversed().take(20) }
        given(messageRepository.findFirstByConversationIdOrderByIdDesc(30L)).willAnswer { messages.lastOrNull() }
        given(messageRepository.findAllByConversationIdOrderByIdAsc(30L)).willAnswer { messages.toList() }
        given(messageRepository.save(any(AiMessage::class.java))).willAnswer { call ->
            call.getArgument<AiMessage>(0).also {
                ReflectionTestUtils.setField(it, "id", messages.size + 1L)
                messages += it
            }
        }
        // 실행하기 전의 장보기는 비어 있고, 실행한 뒤에는 우유가 있다.
        given(lifeContextService.build(anyLong(), any(), any(), any(), anyArg(mutableSetOf()))).willAnswer {
            LifeContext(shopping = if (executed.isEmpty()) emptyList() else listOf("우유"))
        }
        given(actionService.isEnabled()).willReturn(true)
        // mock은 목록을 돌려주는 함수에 null이 아니라 빈 목록을 준다.
        given(actionService.findResults(anyLong(), anyArg(""))).willReturn(null)
        given(actionService.findTalkState(anyLong(), anyArg(emptySet()))).willReturn(TalkState(pending = null, canUndo = false))
        given(actionService.execute(anyLong(), anyArg(""), anyArg(emptyList()), any())).willAnswer { call ->
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive())
            executed += Executed(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3))
            results
        }
        given(actionService.refresh(anyLong(), anyArg(emptyList()))).willAnswer { it.getArgument(1) }
    }

    @AfterTest
    fun stop() = server.stop(0)

    private fun say(
        question: String,
        conversationId: Long? = 30L,
        requestId: String? = null,
        cloneId: Long? = null,
        personaId: Long? = null,
        deviceCapabilities: Set<DeviceCapability>? = null,
        wakeUpProposalId: Long? = null,
    ) = service.send(
        SendChatQuestionReqDto(ME, conversationId, question, cloneId, personaId, requestId, deviceCapabilities, wakeUpProposalId),
    )

    @Test
    fun `꺼져 있으면 plan을 부르지 않고 지금처럼 답한다`() {
        given(actionService.isEnabled()).willReturn(false)

        val answer = say("우유 추가해줘")

        assertTrue(planBodies.isEmpty())
        assertTrue(executed.isEmpty())
        assertFalse(chatBodies.single().has("actionResults"))
        assertEquals(emptyList(), answer.actions)
    }

    @Test
    fun `앱이 할 수 있는 일을 plan과 실행에 넘기고 폰이 할 일은 저장하지 않는다`() {
        given(actionService.isDeviceEnabled()).willReturn(true)
        val device = DeviceCommand(ActionKind.SEND_SMS, name = "민수", body = "십 분 늦어")
        val waiting = ActionResult("SEND_SMS", ActionStatus.WAITING_DEVICE, "보낼게요.", actionId = 103L, device = device)
        results = listOf(waiting)

        val answer = say("민수한테 늦는다고 보내줘", deviceCapabilities = setOf(DeviceCapability.SMS))

        assertEquals("[\"SMS\"]", planBodies.single().path("deviceCapabilities").toString())
        assertEquals(setOf(DeviceCapability.SMS), executed.single().capabilities)
        // AI는 폰이 할 일을 쓰지 않는다.
        val told = chatBodies.single().path("actionResults").single()
        assertEquals("WAITING_DEVICE", told.path("status").asText())
        assertFalse(told.has("device"))
        assertEquals(listOf(waiting.copy(device = null)), messages.last().actions)
        assertEquals(103L, answer.actions.single().actionId)
    }

    @Test
    fun `깨워주기 제안을 보고 한 말은 물어본 글을 plan에 넘기고 제안의 답으로 실행한다`() {
        given(actionService.isDeviceEnabled()).willReturn(true)
        given(actionService.findTalkState(anyLong(), anyArg(emptySet()))).willReturn(TalkState(pending = "우유를 지울까요?", canUndo = false))
        given(proposalService.findAsk(ME, 5L)).willReturn("07:00에 깨워 줄까요?")
        planReply = 200 to """{"commands":[{"kind":"CONFIRM"}]}"""
        val alarm = setOf(DeviceCapability.ALARM)
        val waiting = ActionResult("SET_ALARM", ActionStatus.WAITING_DEVICE, "맞출게요.", actionId = 201L)
        given(proposalService.answer(ME, 5L, "chat:r1", listOf(ActionCommand("CONFIRM")), alarm)).willReturn(listOf(waiting))

        val answer = say("응", requestId = "r1", deviceCapabilities = alarm, wakeUpProposalId = 5L)

        assertEquals("07:00에 깨워 줄까요?", planBodies.single().path("pending").asText())
        assertEquals(listOf(waiting), answer.actions)
        assertTrue(executed.isEmpty())
    }

    @Test
    fun `지났거나 본인 것이 아닌 제안이면 없는 것처럼 답한다`() {
        given(proposalService.findAsk(ME, 5L)).willReturn(null)

        say("우유 추가해줘", wakeUpProposalId = 5L)

        assertFalse(planBodies.single().has("pending"))
        assertEquals(ME, executed.single().memberId)
    }

    @Test
    fun `모두 끈 앱은 빈 목록을 넘기고 폰 명령을 모르는 앱과 꺼진 설정은 전과 같다`() {
        given(actionService.isDeviceEnabled()).willReturn(true)
        say("7시에 깨워줘", deviceCapabilities = emptySet())
        say("7시에 깨워줘")
        given(actionService.isDeviceEnabled()).willReturn(false)
        say("7시에 깨워줘", deviceCapabilities = setOf(DeviceCapability.ALARM))

        assertEquals("[]", planBodies.first().path("deviceCapabilities").toString())
        assertTrue(planBodies.drop(1).none { it.has("deviceCapabilities") })
        assertEquals(listOf(emptySet(), null, null), executed.map { it.capabilities })
    }

    @Test
    fun `시킨 일을 본인 데이터에 실행하고 결과와 실행한 뒤의 생활 정보로 답한다`() {
        given(actionService.findTalkState(ME, emptySet())).willReturn(TalkState(pending = null, canUndo = true))

        val answer = say("우유 추가해줘")

        val plan = planBodies.single()
        assertEquals("우유 추가해줘", plan.path("message").asText())
        assertEquals("ko", plan.path("language").asText())
        assertTrue(plan.path("canUndo").asBoolean())
        assertFalse(plan.has("pending"))
        assertTrue(plan.path("now").asText().endsWith("+09:00"))
        assertEquals(ME, executed.single().memberId)
        assertEquals(listOf(ActionCommand("ADD_SHOPPING", title = "우유", all = false)), executed.single().commands)
        val chat = chatBodies.single()
        val result = chat.path("actionResults").single()
        assertEquals("DONE", result.path("status").asText())
        assertEquals(MILK.text, result.path("text").asText())
        assertEquals("우유", chat.path("lifeContext").path("shopping")[0].asText())
        assertEquals(listOf(MILK), answer.actions)
        assertEquals("답변", answer.content)
        assertEquals(listOf(emptyList(), listOf(MILK)), messages.map { it.actions })
        assertTrue(messages.last().personal)
    }

    @Test
    fun `AI가 보낸 명령은 repeatDays와 모르는 kind까지 그대로 실행에 넘긴다`() {
        planReply = 200 to
            """{"commands":[{"kind":"ADD_TASK","title":"이불 빨래","date":"2026-12-25","repeatDays":7,"later":1},{"kind":"FLY"}]}"""

        say("금요일부터 매주 이불 빨래 추가해줘")

        assertEquals(
            listOf(ActionCommand("ADD_TASK", title = "이불 빨래", date = "2026-12-25", repeatDays = 7), ActionCommand("FLY")),
            executed.single().commands,
        )
    }

    @Test
    fun `AI가 보낸 요일과 장소도 그대로 실행에 넘긴다`() {
        planReply = 200 to
            """{"commands":[{"kind":"ADD_TASK","title":"분리수거","weekdays":["TUESDAY","THURSDAY"],"time":"20:00","location":"1층"}]}"""

        say("매주 화요일 목요일 저녁 8시에 1층에서 분리수거 넣어줘")

        val weekdays = listOf("TUESDAY", "THURSDAY")
        assertEquals(
            listOf(ActionCommand("ADD_TASK", title = "분리수거", time = "20:00", weekdays = weekdays, location = "1층")),
            executed.single().commands,
        )
    }

    @Test
    fun `시킨 일이 없으면 plan을 기다리는 동안 만든 생활 정보로 지금처럼 답한다`() {
        planReply = 200 to NO_COMMAND
        var builds = 0
        given(lifeContextService.build(anyLong(), any(), any(), any(), anyArg(mutableSetOf()))).willAnswer {
            builds++
            // plan 요청이 나간 뒤에야 끝난다. 차례로 부르면 여기서 멈춘다.
            assertTrue(planArrived.await(5, TimeUnit.SECONDS))
            LifeContext(calendarConnected = false)
        }

        val answer = say("살려줘")

        assertEquals(1, builds)
        assertTrue(executed.isEmpty())
        assertFalse(chatBodies.single().has("actionResults"))
        assertEquals(emptyList(), answer.actions)
        assertFalse(messages.last().personal)
    }

    @Test
    fun `plan이 실패하면 분명히 시킨 말에만 하지 못했다는 결과를 넣고 답은 이어 간다`() {
        planReply = 504 to """{"title":"t","status":504,"detail":"d","code":"UPSTREAM_TIMEOUT","retryable":true}"""

        val asked = say("우유 추가해줘")
        val told = say("오늘 친구 만났어")

        assertTrue(executed.isEmpty())
        assertEquals(ActionStatus.FAILED, asked.actions.single().status)
        assertEquals(
            "FAILED",
            chatBodies[0]
                .path("actionResults")
                .single()
                .path("status")
                .asText(),
        )
        assertEquals(emptyList(), told.actions)
        assertFalse(chatBodies[1].has("actionResults"))
        assertEquals("답변", told.content)
    }

    @Test
    fun `plan API가 없는 옛 AI 서비스면 지금처럼 답한다`() {
        planReply = 404 to """{"title":"t","status":404,"detail":"d","code":"NOT_FOUND","retryable":false}"""

        assertEquals(emptyList(), say("우유 추가해줘").actions)
        assertFalse(chatBodies.single().has("actionResults"))
    }

    @Test
    fun `실행한 뒤 답변 생성이 실패하면 결과의 글을 답으로 저장하고 돌려준다`() {
        chatStatus = 503
        val searchDay = LocalDate.of(2026, 12, 24)
        given(webSearchService.reserve(ME)).willReturn(searchDay)
        results =
            listOf(MILK, ActionResult("COMPLETE_TASK", ActionStatus.AMBIGUOUS, "어느 것인지 알려 주세요.", candidates = listOf("이불 빨래", "수건 빨래")))

        val answer = say("우유 추가하고 빨래 했어")

        assertEquals("장보기에 '우유'를 추가했어요.\n어느 것인지 알려 주세요. (이불 빨래, 수건 빨래)", answer.content)
        assertEquals(results, answer.actions)
        assertEquals(answer.content, messages.last().content)
        assertTrue(messages.last().personal)
        // 찾았는지 모르므로 센 횟수를 돌려주지 않는다.
        verify(webSearchService, never()).release(ME, searchDay)
    }

    @Test
    fun `시킨 일이 5개를 넘어 AI가 뒤의 것을 빼면 답변 요청에 알린다`() {
        planReply = 200 to """{"commands":[{"kind":"ADD_SHOPPING","title":"우유"}],"truncated":true}"""
        say("우유, 두부, 콩나물, 달걀, 파, 양파 추가해줘")
        planReply = 200 to """{"commands":[{"kind":"ADD_SHOPPING","title":"우유"}],"truncated":false}"""
        say("우유 추가해줘")
        // truncated가 없던 옛 AI 서비스
        planReply = 200 to """{"commands":[{"kind":"ADD_SHOPPING","title":"우유"}]}"""
        say("우유 추가해줘")

        assertEquals(listOf(true, false, false), chatBodies.map { it.path("actionsTruncated").asBoolean() })
    }

    @Test
    fun `AI가 5개를 넘게 보내 server가 잘라도 답변 요청에 알린다`() {
        planReply = 200 to """{"commands":[${List(6) { """{"kind":"ADD_SHOPPING","title":"물건$it"}""" }.joinToString()}]}"""

        say("여섯 개 추가해줘")

        assertEquals(5, executed.single().commands.size)
        assertTrue(chatBodies.single().path("actionsTruncated").asBoolean())
    }

    @Test
    fun `뒤의 것을 뺀 뒤 답변 생성이 실패하면 나머지는 하지 못했다고 덧붙인다`() {
        chatStatus = 503
        planReply = 200 to """{"commands":[{"kind":"ADD_SHOPPING","title":"우유"}],"truncated":true}"""

        val answer = say("우유, 두부, 콩나물, 달걀, 파, 양파 추가해줘")

        assertEquals("${MILK.text}\n한 번에 5개까지만 할 수 있어서 나머지는 아직 하지 못했어요. 다시 말해 주세요.", answer.content)
        assertEquals(listOf(MILK), answer.actions)
        assertEquals(answer.content, messages.last().content)
    }

    @Test
    fun `아무것도 실행하지 않았으면 답변 생성 실패를 그대로 알리고 저장하지 않는다`() {
        chatStatus = 503
        planReply = 200 to NO_COMMAND
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertFailsWith<ExpectedException> { say("안녕") }.status)

        planReply = 503 to "{}"
        assertFailsWith<ExpectedException> { say("우유 추가해줘") }
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `시키지 않은 지난 이야기에서 찾지 못한 일은 빼고 평소처럼 답한다`() {
        val task = ActionResult("COMPLETE_TASK", ActionStatus.NOT_FOUND, "'등산' 할 일을 찾지 못했어요.")
        val item = ActionResult("CHECK_SHOPPING", ActionStatus.NOT_FOUND, "'bed' 장보기 항목을 찾지 못했어요.")
        results = listOf(task, item)

        val told = say("주말에 등산 갔다 왔어", requestId = "r-1")
        say("i bought a new bed and it squeaks")
        given(actionService.findResults(ME, executed.first().requestKey)).willReturn(results)
        val again = say("주말에 등산 갔다 왔어", requestId = "r-1")

        assertEquals(listOf(emptyList(), emptyList()), listOf(told, again).map { it.actions })
        assertEquals("답변", told.content)
        assertTrue(chatBodies.none { it.has("actionResults") })
        assertTrue(messages.all { it.actions.isEmpty() })
        chatStatus = 503
        assertFailsWith<ExpectedException> { say("주말에 등산 갔다 왔어") }
    }

    @Test
    fun `분명히 시켰거나 찾은 일과 다른 종류의 결과는 빼지 않는다`() {
        val missing = ActionResult("COMPLETE_TASK", ActionStatus.NOT_FOUND, "'빨래' 할 일을 찾지 못했어요.")
        val completed = ActionResult("COMPLETE_TASK", ActionStatus.DONE, "'빨래' 할 일을 오늘 한 것으로 표시했어요.", 103L, true)
        val postponed = ActionResult("POSTPONE_TASK", ActionStatus.NOT_FOUND, "'빨래' 할 일을 찾지 못했어요.")

        results = listOf(missing)
        assertEquals(results, say("빨래 완료해줘").actions)
        results = listOf(missing, completed, postponed)
        assertEquals(listOf(completed, postponed), say("빨래 했어").actions)
    }

    @Test
    fun `확인을 기다리는 긴 글은 이모지를 반으로 자르지 않고 1000자까지만 보낸다`() {
        results = listOf(ActionResult("ADD_TIP", ActionStatus.NEEDS_CONFIRM, "노하우를 올릴까요?", actionId = 103L))
        say("노하우 올려줘")
        given(
            actionService.findTalkState(ME, setOf(103L)),
        ).willReturn(TalkState(pending = "가".repeat(999) + "🍲".repeat(500), canUndo = false))
        results = listOf(ActionResult("CONFIRM", ActionStatus.DONE, "노하우를 올렸어요.", actionId = 103L))

        assertEquals(results, say("응").actions)
        assertEquals("가".repeat(999) + "🍲", planBodies.last().path("pending").asText())
    }

    @Test
    fun `가족의 질문이 든 답변은 AI에 다시 보내지 않지만 그 답변이 물어본 일에는 답할 수 있다`() {
        val asked =
            ActionResult("ANSWER_PARENT", ActionStatus.NEEDS_CONFIRM, "'민지'의 질문 '된장찌개 간은?'에 답을 보낼까요?", actionId = 103L)
        results = listOf(asked)
        say("민지 질문에 국간장 넣으라고 답해 줘")
        assertEquals(listOf(0L), messages.last().familyItemIds)
        given(actionService.findTalkState(ME, setOf(103L))).willReturn(TalkState(pending = asked.text, canUndo = false))
        results = listOf(ActionResult("CONFIRM", ActionStatus.DONE, "'민지'에게 답을 보냈어요.", actionId = 103L))

        say("응")

        assertEquals(asked.text, planBodies.last().path("pending").asText())
        listOf(planBodies.last(), chatBodies.last()).forEach { body ->
            assertEquals(listOf("USER"), body.path("history").map { it.path("role").asText().uppercase() })
        }
        assertEquals(emptyList(), messages.last().familyItemIds)
    }

    @Test
    fun `바로 앞 답변이 물어본 일만 확인을 기다리는 일로 본다`() {
        results = listOf(ASK_MILK)
        say("우유 지워줘")
        given(actionService.findTalkState(ME, setOf(102L))).willReturn(TalkState(pending = ASK_MILK.text, canUndo = false))
        planReply = 200 to NO_COMMAND

        say("오늘 뭐 먹지?")
        say("응")

        assertEquals(ASK_MILK.text, planBodies[1].path("pending").asText())
        assertFalse(planBodies[2].has("pending"))
    }

    @Test
    fun `같은 requestId로 다시 보내면 plan과 실행 없이 처음 결과로 답한다`() {
        say("응", requestId = "r-1")
        val key = executed.single().requestKey
        given(actionService.findResults(ME, key)).willReturn(listOf(MILK))

        val again = say("응", requestId = "r-1")

        assertEquals(1, executed.size)
        assertEquals(1, planBodies.size)
        assertEquals(listOf(MILK), again.actions)
        assertEquals(
            MILK.text,
            chatBodies
                .last()
                .path("actionResults")
                .single()
                .path("text")
                .asText(),
        )
    }

    @Test
    fun `requestId가 없어도 앞 답변이 저장되기 전에 온 같은 질문은 같은 요청으로 본다`() {
        messages += AiMessage(conversationId = 30L, role = ChatRole.USER, content = "안녕", id = 1L)
        given(messageRepository.save(any(AiMessage::class.java))).willAnswer { call ->
            call.getArgument<AiMessage>(0).also { ReflectionTestUtils.setField(it, "id", 9L) }
        }
        say("우유 추가해줘")
        say("우유 추가해줘")
        say("두부 추가해줘")
        messages += AiMessage(conversationId = 30L, role = ChatRole.USER, content = "우유 추가해줘", id = 2L)
        say("우유 추가해줘")

        val keys = executed.map { it.requestKey }
        assertEquals(keys[0], keys[1])
        assertEquals(3, keys.toSet().size)
        say("우유 추가해줘", conversationId = null)
        say("우유 추가해줘", conversationId = null)
        assertNotEquals(executed[4].requestKey, executed[5].requestKey)
    }

    @Test
    fun `부모 클론과 페르소나 대화에서도 요청한 회원의 것을 실행한다`() {
        val profile = listOf(CloneProfileItem(1, ProfileCategory.ADVICE, "요약", "인용", 1))
        given(cloneService.findUsableClone(FindUsableProfileReqDto(ME, 7L))).willReturn(UsableClone(2L, ParentLabel.MOM, profile))
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(ME, 7L))).willReturn(profile)
        given(personaService.findOwnedForPrompt(AiPersonaIdReqDto(ME, 5L))).willReturn(AiPersonaPromptData("할머니", "할머니", null, null))

        assertEquals(listOf(MILK), say("우유 추가해줘", cloneId = 7L).actions)
        assertEquals(listOf(MILK), say("우유 추가해줘", personaId = 5L).actions)

        assertEquals(listOf(ME, ME), executed.map { it.memberId })
        assertTrue(chatBodies[0].has("parentProfile"))
        assertTrue(chatBodies[1].has("customPersona"))
    }

    @Test
    fun `다른 회원의 대화나 페르소나를 보내면 아무것도 실행하지 않는다`() {
        given(personaService.findOwnedForPrompt(AiPersonaIdReqDto(ME, 99L)))
            .willThrow(ExpectedException("페르소나를 찾을 수 없습니다.", HttpStatus.NOT_FOUND))

        assertFailsWith<ExpectedException> { say("우유 추가해줘", conversationId = 31L) }
        assertFailsWith<ExpectedException> { say("우유 추가해줘", personaId = 99L) }

        assertTrue(executed.isEmpty())
        assertTrue(planBodies.isEmpty())
    }

    @Test
    fun `대화를 다시 열면 지금 되돌릴 수 있는지에 맞춰 보여 준다`() {
        say("우유 추가해줘")
        val undone = MILK.copy(actionId = null, undoable = false)
        given(actionService.refresh(ME, listOf(emptyList(), listOf(MILK)))).willReturn(listOf(emptyList(), listOf(undone)))

        assertEquals(listOf(emptyList(), listOf(undone)), service.queryMessages(QueryChatMessagesReqDto(ME, 30L)).map { it.actions })
    }

    private fun HttpExchange.reply(
        status: Int,
        type: String,
        body: String,
    ) {
        val bytes = body.toByteArray()
        responseHeaders.add("Content-Type", type)
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    /** Kotlin의 non-null 매개변수에 쓰는 any(). */
    private fun <T> anyArg(value: T): T {
        any<T>()
        return value
    }
}
