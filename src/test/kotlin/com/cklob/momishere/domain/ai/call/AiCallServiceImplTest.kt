package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleResDto
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.ai.action.AiActionProperties
import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.chat.FindCallHistoryReqDto
import com.cklob.momishere.domain.ai.clone.CloneProfileItem
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.FindUsableProfileReqDto
import com.cklob.momishere.domain.ai.clone.ProfileCategory
import com.cklob.momishere.domain.ai.context.AiRecordsProperties
import com.cklob.momishere.domain.ai.context.LifeContextService
import com.cklob.momishere.domain.ai.memory.MemoryService
import com.cklob.momishere.domain.ai.persona.AiPersonaIdReqDto
import com.cklob.momishere.domain.ai.persona.AiPersonaPromptData
import com.cklob.momishere.domain.ai.persona.AiPersonaService
import com.cklob.momishere.domain.ai.voice.DefaultVoiceOption
import com.cklob.momishere.domain.ai.voice.DefaultVoiceProperties
import com.cklob.momishere.domain.ai.voiceclone.VoiceCloneService
import com.cklob.momishere.domain.ai.voiceclone.VoiceSource
import com.cklob.momishere.domain.ai.wakeup.CallWakeUpProposal
import com.cklob.momishere.domain.ai.wakeup.WakeUpProposalService
import com.cklob.momishere.domain.ai.websearch.WebSearchService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.checkincall.CheckInCallService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.ai.CallTicketIssuer
import com.cklob.momishere.global.ai.CallVoice
import com.cklob.momishere.global.ai.client.infrastructure.Serializer
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.ai.client.models.LifeContext
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.JsonNode
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.http.HttpStatus
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.Base64
import java.util.HexFormat
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiCallServiceImplTest {
    private val aiCallRepository = mock(AiCallRepository::class.java)
    private val aiStyleService = mock(AiStyleService::class.java)
    private val routineService = mock(RoutineService::class.java)
    private val cloneService = mock(CloneService::class.java)
    private val aiPersonaService = mock(AiPersonaService::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val voiceCloneService = mock(VoiceCloneService::class.java)
    private val checkInCallService = mock(CheckInCallService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }
    private val properties =
        AiServiceProperties(
            callWsUrl = "wss://ai.test/v1/calls",
            callTicketSecret = "0123456789abcdef0123456789abcdef",
        )
    private val chatService = mock(ChatService::class.java)
    private val lifeContextService = mock(LifeContextService::class.java)
    private val callMemoService = mock(CallMemoService::class.java)
    private val memoryService = mock(MemoryService::class.java)
    private val wakeUpProposalService = mock(WakeUpProposalService::class.java)
    private val webSearchService = mock(WebSearchService::class.java)
    private val callTicketIssuer = CallTicketIssuer(properties)
    private val transactionTemplate =
        object : TransactionTemplate() {
            override fun <T> execute(action: TransactionCallback<T>): T? = action.doInTransaction(mock(TransactionStatus::class.java))
        }
    private val service = service(AiActionProperties())

    private fun service(
        actionProperties: AiActionProperties,
        recordsProperties: AiRecordsProperties = AiRecordsProperties(),
    ) = AiCallServiceImpl(
        aiCallRepository = aiCallRepository,
        aiStyleService = aiStyleService,
        routineService = routineService,
        cloneService = cloneService,
        aiPersonaService = aiPersonaService,
        connectService = connectService,
        voiceCloneService = voiceCloneService,
        checkInCallService = checkInCallService,
        memberService = memberService,
        chatService = chatService,
        lifeContextService = lifeContextService,
        callMemoService = callMemoService,
        memoryService = memoryService,
        wakeUpProposalService = wakeUpProposalService,
        webSearchService = webSearchService,
        callTicketIssuer = callTicketIssuer,
        properties = properties,
        actionProperties = actionProperties,
        recordsProperties = recordsProperties,
        transactionTemplate = transactionTemplate,
        defaultVoices =
            DefaultVoiceProperties(
                listOf(DefaultVoiceOption(key = "mom-warm", persona = CallPersona.MOM, name = "포근한 목소리", voiceId = "MomWarm1")),
            ),
    )

    @Test
    fun `진행 중인 통화에서만 회원을 찾는다`() {
        fun call(startedAt: Instant) =
            AiCall(memberId = 3L, persona = CallPersona.MOM, model = "m", setupLatencyMs = 1, startedAt = startedAt)
        val ongoing = call(Instant.now().minusSeconds(60))
        val stale = call(Instant.now() - properties.callTicketTtl - properties.callMaxDuration - Duration.ofSeconds(1))
        given(aiCallRepository.findById(1L)).willReturn(Optional.of(ongoing))
        given(aiCallRepository.findById(2L)).willReturn(Optional.of(stale))
        given(aiCallRepository.findById(3L)).willReturn(Optional.empty())

        assertEquals(3L, service.findOngoingMemberId(1L))
        ongoing.end(summarizeLatency(emptyList()), bargeInCount = 0)
        listOf(1L, 2L, 3L).forEach {
            assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.findOngoingMemberId(it) }.status)
        }
    }

    @Test
    fun `말로 시킨 일을 켜고 비밀값도 있을 때만 티켓에 canAct를 넣는다`() {
        givenBasicCall()

        fun canAct(properties: AiActionProperties): Boolean {
            val ticket = service(properties).start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM)).ticket
            return Serializer.jacksonObjectMapper
                .readTree(Base64.getUrlDecoder().decode(ticket.split(".")[1]))
                .path("canAct")
                .asBoolean()
        }

        assertTrue(canAct(AiActionProperties(enabled = true, token = "secret")))
        assertFalse(canAct(AiActionProperties(enabled = true, token = " ")))
        assertFalse(canAct(AiActionProperties(enabled = false, token = "secret")))
    }

    @Test
    fun `폰 명령을 켜고 앱이 알렸을 때만 할 수 있는 일을 통화와 티켓에 남긴다`() {
        givenBasicCall()
        val saved = mutableListOf<AiCall>()
        given(aiCallRepository.save(anyCall())).willAnswer { invocation ->
            val call = invocation.getArgument<AiCall>(0).also { saved += it }
            AiCall(memberId = call.memberId, persona = call.persona, model = call.model, setupLatencyMs = 1, id = 42L)
        }

        fun claim(
            device: Boolean,
            capabilities: Set<DeviceCapability>?,
        ): String? {
            val ticket =
                service(AiActionProperties(enabled = true, token = "secret", device = device))
                    .start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, deviceCapabilities = capabilities))
                    .ticket
            return Serializer.jacksonObjectMapper
                .readTree(Base64.getUrlDecoder().decode(ticket.split(".")[1]))
                .get("deviceCapabilities")
                ?.toString()
        }

        assertEquals("[\"SMS\"]", claim(true, setOf(DeviceCapability.SMS)))
        assertEquals("[]", claim(true, emptySet()))
        assertNull(claim(true, null))
        assertNull(claim(false, setOf(DeviceCapability.SMS)))
        assertEquals(listOf(listOf("SMS"), emptyList(), null, null), saved.map { it.deviceCapabilities })
        given(aiCallRepository.findById(1L)).willReturn(Optional.of(saved.first()))
        assertEquals(OngoingCallDto(1L, setOf(DeviceCapability.SMS)), service.findOngoingCall(1L))
    }

    @Test
    fun `알람을 맞출 수 있는 앱의 통화에만 깨워주기 제안을 티켓에 넣는다`() {
        givenBasicCall()
        val at = OffsetDateTime.parse("2026-12-25T09:00:00+09:00")
        given(wakeUpProposalService.takeForCall(1L)).willReturn(CallWakeUpProposal("면접", at, at.minusHours(2)), null)

        fun claim(capabilities: Set<DeviceCapability>?): String? {
            val ticket =
                service(AiActionProperties(enabled = true, token = "secret", device = true))
                    .start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, deviceCapabilities = capabilities))
                    .ticket
            return Serializer.jacksonObjectMapper
                .readTree(Base64.getUrlDecoder().decode(ticket.split(".")[1]))
                .get("wakeUpProposal")
                ?.toString()
        }

        assertNull(claim(null))
        assertNull(claim(setOf(DeviceCapability.SMS)))
        verify(wakeUpProposalService, never()).takeForCall(anyLong())
        assertEquals(
            """{"title":"면접","eventAt":"2026-12-25T09:00:00+09:00","wakeAt":"2026-12-25T07:00:00+09:00"}""",
            claim(setOf(DeviceCapability.ALARM)),
        )
        assertNull(claim(setOf(DeviceCapability.ALARM)))
    }

    @Test
    fun `기록 묻기를 켜고 비밀값도 있을 때만 티켓에 canLookup을 넣는다`() {
        givenBasicCall()

        fun canLookup(
            enabled: Boolean,
            token: String,
        ): Boolean {
            val ticket =
                service(AiActionProperties(token = token), AiRecordsProperties(enabled))
                    .start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM))
                    .ticket
            return Serializer.jacksonObjectMapper.readTree(Base64.getUrlDecoder().decode(ticket.split(".")[1])).has("canLookup")
        }

        assertTrue(canLookup(enabled = true, token = "secret"))
        assertFalse(canLookup(enabled = true, token = " "))
        assertFalse(canLookup(enabled = false, token = "secret"))
    }

    @Test
    fun `통화 하나를 정해 둔 횟수로 세고 셀 수 있을 때만 티켓에 canSearch를 넣는다`() {
        givenBasicCall()
        given(webSearchService.reserve(1L, SEARCHES_PER_CALL)).willReturn(LocalDate.of(2026, 12, 24), null)

        fun claims(): JsonNode {
            val ticket = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM)).ticket
            return Serializer.jacksonObjectMapper.readTree(Base64.getUrlDecoder().decode(ticket.split(".")[1]))
        }

        assertTrue(claims().path("canSearch").asBoolean())
        assertFalse(claims().has("canSearch"))
    }

    @Test
    fun `personaId를 넘기면 통화 context JSON에 customPersona와 tonePreset style이 담긴다`() {
        given(aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(1L, 3L))).willReturn(
            AiPersonaPromptData(
                name = "다정한 엄마",
                relationLabel = "엄마",
                traits = "늘 따뜻하게 말해준다",
                tonePreset = AiStyle.METICULOUS,
            ),
        )
        given(connectService.listConnections(1L)).willReturn(emptyList())
        given(aiCallRepository.save(anyCall())).willAnswer { invocation ->
            val c = invocation.getArgument<AiCall>(0)
            AiCall(memberId = c.memberId, persona = c.persona, model = c.model, setupLatencyMs = c.setupLatencyMs, id = 42L)
        }

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, personaId = 3L))

        val contextJson = Serializer.jacksonObjectMapper.readTree(res.context)
        assertEquals("thorough", contextJson.path("style").asText())
        assertEquals("다정한 엄마", contextJson.path("customPersona").path("name").asText())
        assertEquals("엄마", contextJson.path("customPersona").path("relationLabel").asText())
        assertEquals("늘 따뜻하게 말해준다", contextJson.path("customPersona").path("traits").asText())
        verify(aiStyleService, never()).get(GetAiStyleReqDto(1L))
    }

    @Test
    fun `본인 소유가 아닌 personaId로 통화를 시작하면 404다`() {
        given(aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(1L, 99L)))
            .willThrow(ExpectedException("페르소나를 찾을 수 없습니다.", HttpStatus.NOT_FOUND))

        val ex =
            assertFailsWith<ExpectedException> {
                service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, personaId = 99L))
            }

        assertEquals(HttpStatus.NOT_FOUND, ex.status)
    }

    @Test
    fun `최근 대화를 통화 맥락에 넣고 ctxHash는 보내는 문자열과 같다`() {
        givenBasicCall()
        given(chatService.findCallHistory(FindCallHistoryReqDto(1L, null)))
            .willReturn(listOf(ChatTurn(ChatTurn.Role.USER, "김치찌개 끓일 거야 🍲")))

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM))

        val history = Serializer.jacksonObjectMapper.readTree(res.context).path("history")
        assertEquals(1, history.size())
        assertEquals("user", history[0].path("role").asText())
        assertEquals("김치찌개 끓일 거야 🍲", history[0].path("content").asText())
        val claims = Serializer.jacksonObjectMapper.readTree(Base64.getUrlDecoder().decode(res.ticket.split(".")[1]))
        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(res.context.toByteArray()))
        assertEquals(hash, claims.path("ctxHash").asText())
        assertEquals(false, claims.has("checkIn"))
        assertEquals(false, claims.has("keepMemo"))
        assertEquals(AI_CALL_NOTICE, res.notice)
    }

    @Test
    fun `대화가 없거나 조회가 실패하면 지금과 같은 맥락으로 통화를 시작한다`() {
        givenBasicCall()
        given(chatService.findCallHistory(FindCallHistoryReqDto(1L, null)))
            .willReturn(emptyList())
            .willThrow(IllegalStateException("db down"))

        repeat(2) {
            val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM))

            assertEquals("""{"style":"gentle","history":[]}""", res.context)
        }
    }

    @Test
    fun `쓸 수 있는 클론이면 그 클론의 대화를 찾고 쓸 수 없으면 기본 AI의 대화를 찾는다`() {
        givenBasicCall()
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, 7L))).willReturn(
            listOf(CloneProfileItem(id = 1, category = ProfileCategory.ADVICE, summary = "요약", quote = "인용", questionNo = 1)),
        )
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(1L, 9L))).willReturn(emptyList())

        service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, cloneId = 7L))
        service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, cloneId = 9L))

        verify(chatService).findCallHistory(FindCallHistoryReqDto(1L, 7L))
        verify(chatService).findCallHistory(FindCallHistoryReqDto(1L, null))
    }

    @Test
    fun `채팅과 같은 생활 정보를 맥락에 넣고 요약을 남길 통화면 티켓과 안내에 담는다`() {
        givenBasicCall()
        given(lifeContextService.build(1L, null)).willReturn(LifeContext(shopping = listOf("우유"), tasks = emptyList()))
        given(callMemoService.open(42L, 1L, null, emptySet())).willReturn(true)
        given(callMemoService.isEnabled()).willReturn(true)

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM))

        val life = Serializer.jacksonObjectMapper.readTree(res.context).path("lifeContext")
        // 확인하지 못한 부분은 빠지고, 없는 것은 빈 배열로 간다.
        assertEquals("""{"tasks":[],"shopping":["우유"]}""", life.toString())
        val claims = claims(res)
        assertEquals(true, claims.path("keepMemo").asBoolean())
        assertEquals("42", claims.path("sid").asText())
        assertEquals(AI_CALL_MEMO_NOTICE, res.notice)
        assertFalse(claims.has("remember"))
    }

    @Test
    fun `이어받은 답변과 지난 요약의 근거를 이번 통화 요약의 근거로 적어 둔다`() {
        givenBasicCall()
        given(chatService.findCallHistory(FindCallHistoryReqDto(1L, null))).willAnswer { call ->
            call.getArgument<MutableSet<Long>>(1) += 70L
            listOf(ChatTurn(ChatTurn.Role.USER, "찌개는?"), ChatTurn(ChatTurn.Role.ASSISTANT, "두부는 나중에 넣어"))
        }
        given(lifeContextService.build(1L, null, familyItemIds = mutableSetOf(70L))).willAnswer { call ->
            call.getArgument<MutableSet<Long>>(4) += 71L
            LifeContext()
        }

        service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM))

        verify(callMemoService).open(42L, 1L, null, setOf(70L, 71L))
    }

    @Test
    fun `기억에 동의했고 요약도 남기는 통화만 기억할 사실을 뽑게 하고 안내에 알린다`() {
        givenBasicCall()
        given(memoryService.isActive(1L)).willReturn(true)
        val withoutMemo = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM))
        given(callMemoService.open(42L, 1L, null, emptySet())).willReturn(true)
        given(callMemoService.isEnabled()).willReturn(true)

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM))

        assertFalse(claims(withoutMemo).has("remember"))
        assertEquals(AI_CALL_NOTICE, withoutMemo.notice)
        assertEquals(true, claims(res).path("remember").asBoolean())
        assertEquals("$AI_CALL_MEMO_NOTICE $AI_CALL_MEMORY_NOTICE", res.notice)
    }

    @Test
    fun `AI 가족에 고른 기본 목소리는 기본 음성으로 구분해 티켓에 담는다`() {
        givenBasicCall()
        givenPersonaVoice("mom-warm")

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, personaId = 3L))

        assertEquals("MomWarm1", claims(res).path("voiceId").asText())
        assertEquals("default", claims(res).path("voiceSource").asText())
        assertEquals(VoiceSource.DEFAULT, res.voiceSource)
    }

    @Test
    fun `목소리를 고르지 않았거나 설정에서 빠졌으면 지금처럼 음성 없는 티켓이다`() {
        givenBasicCall()
        listOf(null, "removed-voice").forEach { key ->
            givenPersonaVoice(key)

            val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, personaId = 3L))

            assertFalse(claims(res).has("voiceId"))
            assertFalse(claims(res).has("voiceSource"))
            assertEquals(VoiceSource.DEFAULT, res.voiceSource)
        }
    }

    @Test
    fun `등록한 음색은 고른 기본 목소리보다 먼저 쓰고 등록한 음색으로 구분한다`() {
        givenBasicCall()
        givenPersonaVoice("mom-warm")
        given(voiceCloneService.findCallVoiceId(1L, 20L)).willReturn("ParentVoice1")

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, personaId = 3L, voiceOwnerId = 20L))

        assertEquals("ParentVoice1", claims(res).path("voiceId").asText())
        assertEquals("cloned", claims(res).path("voiceSource").asText())
        assertEquals(VoiceSource.CLONED, res.voiceSource)
    }

    @Test
    fun `부모가 동의를 철회하면 등록한 음색 대신 고른 기본 목소리로 말한다`() {
        givenBasicCall()
        givenPersonaVoice("mom-warm")
        given(voiceCloneService.findCallVoiceId(1L, 20L)).willReturn(null)

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, personaId = 3L, voiceOwnerId = 20L))

        assertEquals("MomWarm1", claims(res).path("voiceId").asText())
        assertEquals("default", claims(res).path("voiceSource").asText())
    }

    @Test
    fun `설정에 회원이 등록한 음색이 잘못 들어가 있으면 그 음성을 쓰지 않는다`() {
        givenBasicCall()
        givenPersonaVoice("mom-warm")
        given(voiceCloneService.isRegisteredVoice("MomWarm1")).willReturn(true)

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, personaId = 3L))

        assertFalse(claims(res).has("voiceId"))
    }

    @Test
    fun `목소리를 안 골랐어도 그 관계로 나눠 둔 첫 번째 기본 목소리로 말한다`() {
        val withGrandpa =
            AiCallServiceImpl(
                aiCallRepository = aiCallRepository,
                aiStyleService = aiStyleService,
                routineService = routineService,
                cloneService = cloneService,
                aiPersonaService = aiPersonaService,
                connectService = connectService,
                voiceCloneService = voiceCloneService,
                checkInCallService = checkInCallService,
                memberService = memberService,
                chatService = chatService,
                lifeContextService = lifeContextService,
                callMemoService = callMemoService,
                memoryService = memoryService,
                wakeUpProposalService = wakeUpProposalService,
                webSearchService = webSearchService,
                callTicketIssuer = callTicketIssuer,
                properties = properties,
                actionProperties = AiActionProperties(),
                recordsProperties = AiRecordsProperties(),
                transactionTemplate = transactionTemplate,
                defaultVoices =
                    DefaultVoiceProperties(
                        listOf(
                            DefaultVoiceOption(key = "mom-warm", persona = CallPersona.MOM, name = "포근한 목소리", voiceId = "MomWarm1"),
                            DefaultVoiceOption(
                                key = "grandpa-steady",
                                persona = CallPersona.DAD,
                                relation = RelationGroup.GRANDPA,
                                name = "점잖은 할아버지 목소리",
                                voiceId = "GrandpaSteady1",
                            ),
                        ),
                    ),
            )
        givenBasicCall()
        given(aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(1L, 3L))).willReturn(
            AiPersonaPromptData(name = "우리 할아버지", relationLabel = "할아버지", traits = null, tonePreset = null, voiceKey = null),
        )

        val res = withGrandpa.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, personaId = 3L))

        assertEquals("GrandpaSteady1", claims(res).path("voiceId").asText())
        assertEquals("default", claims(res).path("voiceSource").asText())
        assertEquals(VoiceSource.DEFAULT, res.voiceSource)
        assertEquals("dad", claims(res).path("persona").asText())
    }

    @Test
    fun `알람의 목소리도 통화처럼 등록한 음색, 고른 기본 목소리, 기본 음성 순서로 고른다`() {
        givenPersonaVoice("mom-warm")
        given(voiceCloneService.findCallVoiceId(1L, 20L)).willReturn("ParentVoice1", null)

        assertEquals(CallVoice("ParentVoice1", VoiceSource.CLONED), service.findVoice(1L, voiceOwnerId = 20L, personaId = 3L))
        // 부모가 동의를 철회했다.
        assertEquals(CallVoice("MomWarm1", VoiceSource.DEFAULT), service.findVoice(1L, voiceOwnerId = 20L, personaId = 3L))
        assertNull(service.findVoice(1L, voiceOwnerId = null, personaId = null))

        given(voiceCloneService.isRegisteredVoice("MomWarm1")).willReturn(true)
        assertNull(service.findVoice(1L, voiceOwnerId = null, personaId = 3L))
    }

    private fun givenPersonaVoice(voiceKey: String?) {
        given(aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(1L, 3L))).willReturn(
            AiPersonaPromptData(name = "우리 엄마", relationLabel = "엄마", traits = null, tonePreset = AiStyle.GENTLE, voiceKey = voiceKey),
        )
    }

    private fun claims(res: AiCallStartResDto) =
        Serializer.jacksonObjectMapper.readTree(Base64.getUrlDecoder().decode(res.ticket.split(".")[1]))

    private fun givenBasicCall() {
        given(aiStyleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(connectService.listConnections(1L)).willReturn(emptyList())
        given(aiCallRepository.save(anyCall())).willReturn(
            AiCall(memberId = 1L, persona = CallPersona.MOM, model = "ai-service", setupLatencyMs = 1, id = 42L),
        )
    }

    private fun anyCall(): AiCall {
        any(AiCall::class.java)
        return AiCall(memberId = 0L, persona = CallPersona.MOM, model = "ai-service", setupLatencyMs = 0)
    }

    @Test
    fun `부모가 클론을 끄면 통화도 그 부모의 가족 지식을 찾지 않는다`() {
        givenBasicCall()
        given(connectService.listConnections(1L)).willReturn(
            listOf(2L, 3L).map { ConnectionResDto(it, it, RelationType.PARENT, canShareDaily = true, parentMemberId = it) },
        )

        fun familyId(): String? {
            val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, cloneId = 7L))
            return Serializer.jacksonObjectMapper
                .readTree(res.context)
                .path("familyId")
                .asText(null)
        }

        assertEquals("2", familyId())
        given(cloneService.findPausedParentIds(1L)).willReturn(setOf(2L))
        assertEquals("3", familyId())
        given(cloneService.findPausedParentIds(1L)).willReturn(setOf(2L, 3L))
        assertEquals(null, familyId())
    }
}
