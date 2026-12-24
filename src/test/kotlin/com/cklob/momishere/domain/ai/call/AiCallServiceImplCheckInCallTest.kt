package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleResDto
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.ai.action.AiActionProperties
import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.clone.CloneResDto
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.CloneStatus
import com.cklob.momishere.domain.ai.clone.FindUsableProfileReqDto
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.ai.context.AiRecordsProperties
import com.cklob.momishere.domain.ai.context.LifeContextService
import com.cklob.momishere.domain.ai.memory.MemoryService
import com.cklob.momishere.domain.ai.persona.AiPersonaService
import com.cklob.momishere.domain.ai.voice.DefaultVoiceProperties
import com.cklob.momishere.domain.ai.voiceclone.VoiceCloneService
import com.cklob.momishere.domain.ai.voiceclone.VoiceSource
import com.cklob.momishere.domain.ai.wakeup.WakeUpProposalService
import com.cklob.momishere.domain.ai.websearch.WebSearchService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.checkincall.CheckInCallResDto
import com.cklob.momishere.domain.checkincall.CheckInCallService
import com.cklob.momishere.domain.checkincall.CheckInCallStatus
import com.cklob.momishere.domain.checkincall.CheckInCaller
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.ai.CallTicketIssuer
import com.cklob.momishere.global.ai.CallVoice
import com.cklob.momishere.global.ai.IssuedCallTicket
import com.cklob.momishere.global.ai.client.models.CallContext
import com.cklob.momishere.global.ai.client.models.CallTicket
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.HttpStatus
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AiCallServiceImplCheckInCallTest {
    private val aiCallRepository = mock(AiCallRepository::class.java)
    private val aiStyleService = mock(AiStyleService::class.java)
    private val routineService = mock(RoutineService::class.java)
    private val cloneService = mock(CloneService::class.java)
    private val aiPersonaService = mock(AiPersonaService::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val voiceCloneService = mock(VoiceCloneService::class.java)
    private val checkInCallService =
        mock(CheckInCallService::class.java).apply { given(findCaller(1L)).willReturn(CheckInCaller(ParentLabel.MOM, null)) }
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }
    private val lifeContextService = mock(LifeContextService::class.java)
    private val callMemoService = mock(CallMemoService::class.java)
    private val memoryService = mock(MemoryService::class.java)
    private val callTicketIssuer = mock(CallTicketIssuer::class.java)
    private val properties = AiServiceProperties(callWsUrl = "wss://ai.example.com/v1/calls")
    private val transactionTemplate =
        TransactionTemplate(
            object : PlatformTransactionManager {
                override fun getTransaction(definition: TransactionDefinition?): TransactionStatus = SimpleTransactionStatus()

                override fun commit(status: TransactionStatus) = Unit

                override fun rollback(status: TransactionStatus) = Unit
            },
        )

    private val service =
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
            chatService = mock(ChatService::class.java),
            lifeContextService = lifeContextService,
            callMemoService = callMemoService,
            memoryService = memoryService,
            wakeUpProposalService = mock(WakeUpProposalService::class.java),
            webSearchService = mock(WebSearchService::class.java),
            callTicketIssuer = callTicketIssuer,
            properties = properties,
            actionProperties = AiActionProperties(),
            recordsProperties = AiRecordsProperties(),
            transactionTemplate = transactionTemplate,
            defaultVoices = DefaultVoiceProperties(),
        )

    @Test
    fun `checkInCallId를 함께 보내 통화를 시작하면 안부 전화를 ACCEPTED로 연결한다`() {
        val now = Instant.parse("2026-12-21T05:00:00Z")
        given(aiStyleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(connectService.listConnections(1L)).willReturn(emptyList())
        given(aiCallRepository.save(anyAiCall())).willReturn(
            AiCall(memberId = 1L, persona = CallPersona.MOM, model = "ai-service", setupLatencyMs = 10, id = 900L),
        )
        given(checkInCallService.accept(1L, 42L, 900L)).willReturn(
            CheckInCallResDto(id = 42L, status = CheckInCallStatus.ACCEPTED, scheduledAt = now, aiCallId = 900L, respondedAt = now),
        )
        given(
            callTicketIssuer.issue(
                userId = 1L,
                callSessionId = "900",
                context = CallContext(style = CallContext.Style.GENTLE, parentProfile = null, familyId = null),
                persona = CallTicket.Persona.MOM,
                voice = null,
                checkIn = true,
            ),
        ).willReturn(IssuedCallTicket(ticket = "ticket-1", expiresAt = now.plusSeconds(60), context = "{}"))

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, checkInCallId = 42L))

        assertEquals(900L, res.callId)
        verify(checkInCallService).accept(1L, 42L, 900L)
    }

    @Test
    fun `아빠 클론이 건 안부 전화를 받으면 그 클론의 아빠 음색으로 말한다`() {
        val now = Instant.parse("2026-12-21T05:00:00Z")
        given(checkInCallService.findCaller(1L)).willReturn(
            CheckInCaller(ParentLabel.DAD, CloneResDto(7L, 1L, 20L, ParentLabel.DAD, CloneStatus.ACTIVE, now, now)),
        )
        given(aiStyleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(connectService.listConnections(1L)).willReturn(emptyList())
        given(voiceCloneService.findCallVoiceId(1L, 20L)).willReturn("dad-voice")
        given(aiCallRepository.save(anyAiCall())).willReturn(
            AiCall(memberId = 1L, persona = CallPersona.DAD, model = "ai-service", setupLatencyMs = 10, id = 903L),
        )
        given(
            callTicketIssuer.issue(
                userId = 1L,
                callSessionId = "903",
                context = CallContext(style = CallContext.Style.GENTLE, parentProfile = null, familyId = null),
                persona = CallTicket.Persona.DAD,
                voice = CallVoice("dad-voice", VoiceSource.CLONED),
                checkIn = true,
            ),
        ).willReturn(IssuedCallTicket(ticket = "ticket-3", expiresAt = now.plusSeconds(60), context = "{}"))

        val res = service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, checkInCallId = 42L))

        assertEquals("ticket-3", res.ticket)
        verify(cloneService).findUsableProfile(FindUsableProfileReqDto(1L, 7L))
    }

    @Test
    fun `checkInCallId가 없으면 안부 전화 서비스를 호출하지 않는다`() {
        val now = Instant.parse("2026-12-21T05:00:00Z")
        given(aiStyleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(connectService.listConnections(1L)).willReturn(emptyList())
        given(aiCallRepository.save(anyAiCall())).willReturn(
            AiCall(memberId = 1L, persona = CallPersona.MOM, model = "ai-service", setupLatencyMs = 10, id = 901L),
        )
        given(
            callTicketIssuer.issue(
                userId = 1L,
                callSessionId = "901",
                context = CallContext(style = CallContext.Style.GENTLE, parentProfile = null, familyId = null),
                persona = CallTicket.Persona.MOM,
                voice = null,
            ),
        ).willReturn(IssuedCallTicket(ticket = "ticket-2", expiresAt = now.plusSeconds(60), context = "{}"))

        service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM))

        verifyNoInteractions(checkInCallService)
    }

    @Test
    fun `안부 전화 수락 검증이 실패하면 티켓을 발급하지 않고 예외를 전파한다`() {
        given(aiStyleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(connectService.listConnections(1L)).willReturn(emptyList())
        given(aiCallRepository.save(anyAiCall())).willReturn(
            AiCall(memberId = 1L, persona = CallPersona.MOM, model = "ai-service", setupLatencyMs = 10, id = 902L),
        )
        given(checkInCallService.accept(1L, 99L, 902L))
            .willThrow(ExpectedException("안부 전화 요청을 찾을 수 없습니다.", HttpStatus.NOT_FOUND))

        val ex =
            assertFailsWith<ExpectedException> {
                service.start(StartAiCallReqDto(memberId = 1L, persona = CallPersona.MOM, checkInCallId = 99L))
            }

        assertEquals(HttpStatus.NOT_FOUND, ex.status)
        verifyNoInteractions(callTicketIssuer)
    }

    private fun anyAiCall(): AiCall {
        any(AiCall::class.java)
        return AiCall(memberId = 0L, persona = CallPersona.MOM, model = "", setupLatencyMs = 0)
    }
}
