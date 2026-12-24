package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.call.AiCallService
import com.cklob.momishere.domain.ai.call.CallMemoService
import com.cklob.momishere.domain.ai.call.OngoingCallDto
import com.cklob.momishere.domain.ai.voiceclone.SynthesizedSpeechResDto
import com.cklob.momishere.domain.ai.voiceclone.VoiceSource
import com.cklob.momishere.domain.auth.MemberRepository
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.security.JwtProvider
import com.cklob.momishere.global.security.SecurityConfig
import org.junit.jupiter.api.BeforeEach
import org.mockito.BDDMockito.given
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.Instant
import kotlin.test.Test

private const val INTERNAL = "/internal/ai-calls/10/actions"
private const val BODY =
    """{"requestId":"t1","memberId":99,"commands":[{"kind":"ADD_SHOPPING","title":"우유","quantity":"2개","all":null}]}"""
private val DONE = ActionResult("ADD_SHOPPING", ActionStatus.DONE, "장보기에 '우유'를 추가했어요.", actionId = 7, undoable = true)

@WebMvcTest(AiActionController::class, CallActionController::class)
@Import(SecurityConfig::class)
abstract class AiActionWebTest {
    @Autowired
    protected lateinit var mockMvc: MockMvc

    @MockitoBean
    protected lateinit var aiActionService: AiActionService

    @MockitoBean
    protected lateinit var alarmVoiceService: AlarmVoiceService

    @MockitoBean
    protected lateinit var aiCallService: AiCallService

    @MockitoBean
    protected lateinit var callMemoService: CallMemoService

    @MockitoBean
    protected lateinit var jwtProvider: JwtProvider

    @MockitoBean
    protected lateinit var memberRepository: MemberRepository

    @BeforeEach
    fun logIn() {
        given(jwtProvider.parseMemberId("member-token")).willReturn(1L)
        given(memberRepository.existsById(1L)).willReturn(true)
    }

    protected fun send(
        path: String,
        token: String?,
        body: String = BODY,
    ): ResultActionsDsl =
        mockMvc.post(path) {
            token?.let { header("Authorization", "Bearer $it") }
            contentType = MediaType.APPLICATION_JSON
            content = body
        }
}

@TestPropertySource(properties = ["ai.actions.enabled=true", "ai.actions.token=internal-token"])
class AiActionControllerTest : AiActionWebTest() {
    @Test
    fun `통화용 경로는 비밀값이 맞을 때만 받고 회원 토큰은 받지 않는다`() {
        listOf(null, "wrong", "internal-toke", "internal-token2", "member-token").forEach { token ->
            send(INTERNAL, token).andExpect { status { isUnauthorized() } }
        }
        verifyNoInteractions(aiActionService, aiCallService)
    }

    @Test
    fun `가족의 질문이 든 결과면 통화 요약을 AI에 다시 보내지 않게 표시한다`() {
        given(aiCallService.findOngoingCall(10L)).willReturn(OngoingCallDto(1L))
        val body = """{"requestId":"t1","commands":[{"kind":"ANSWER_PARENT","body":"국간장","person":"민지"}]}"""
        val commands = listOf(ActionCommand("ANSWER_PARENT", body = "국간장", person = "민지"))
        given(aiActionService.execute(1L, "call:10:t1", commands))
            .willReturn(listOf(ActionResult("ANSWER_PARENT", ActionStatus.NEEDS_CONFIRM, "'민지'의 질문", actionId = 8)))

        send(INTERNAL, "internal-token", body).andExpect { status { isOk() } }

        verify(callMemoService).addFamilyItemIds(10L, setOf(0L))
    }

    @Test
    fun `비밀값은 회원 API에 쓰지 못한다`() {
        send("/v1/ai-actions/7/undo", "internal-token").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `회원은 요청이 아니라 진행 중인 통화에서 찾는다`() {
        given(aiCallService.findOngoingCall(10L)).willReturn(OngoingCallDto(1L))
        given(aiActionService.execute(1L, "call:10:t1", listOf(ActionCommand("ADD_SHOPPING", title = "우유", quantity = "2개"))))
            .willReturn(listOf(DONE))

        send(INTERNAL, "internal-token").andExpect {
            status { isOk() }
            content {
                json(
                    """{"results":[{"kind":"ADD_SHOPPING","status":"DONE","text":"장보기에 '우유'를 추가했어요.",""" +
                        """"actionId":7,"undoable":true,"candidates":[]}]}""",
                )
            }
        }
    }

    @Test
    fun `끝난 통화는 404이고 요청 키가 없으면 400이다`() {
        given(aiCallService.findOngoingCall(10L)).willThrow(ExpectedException("진행 중인 통화가 아닙니다.", HttpStatus.NOT_FOUND))

        send(INTERNAL, "internal-token").andExpect { status { isNotFound() } }
        send(INTERNAL, "internal-token", """{"requestId":" ","commands":[]}""").andExpect { status { isBadRequest() } }
        send(INTERNAL, "internal-token", """{"commands":[]}""").andExpect { status { isBadRequest() } }
        verifyNoInteractions(aiActionService)
    }

    @Test
    fun `폰의 결과는 로그인한 회원의 것으로 받고 결과가 없거나 틀리면 400이다`() {
        val path = "/v1/ai-actions/7/device-result"
        given(aiActionService.reportDevice(1L, 7L, DeviceResultReqDto(DeviceResult.FAILED, "NO_SIM"))).willReturn(DONE)

        send(path, "member-token", """{"result":"FAILED","reason":"NO_SIM"}""").andExpect { status { isOk() } }
        send(path, "member-token", """{"reason":"NO_SIM"}""").andExpect { status { isBadRequest() } }
        send(path, "member-token", """{"result":"MAYBE"}""").andExpect { status { isBadRequest() } }
        send(path, null, """{"result":"SUCCESS"}""").andExpect { status { isUnauthorized() } }
        send(path, "internal-token", """{"result":"SUCCESS"}""").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `통화 중에 폰이 할 일을 앱이 알린 capability로 주고 결과를 다시 물을 수 있다`() {
        val capabilities = setOf(DeviceCapability.ALARM)
        val at = Instant.parse("2026-12-23T22:00:00Z")
        val device = DeviceCommand(ActionKind.SET_ALARM, expiresAt = Instant.parse("2026-12-23T00:02:00Z"), at = at)
        val waiting = ActionResult("SET_ALARM", ActionStatus.WAITING_DEVICE, "맞출게요.", actionId = 7, device = device)
        given(aiCallService.findOngoingCall(10L)).willReturn(OngoingCallDto(1L, capabilities))
        given(aiActionService.execute(1L, "call:10:t2", listOf(ActionCommand("SET_ALARM", time = "07:00")), capabilities))
            .willReturn(listOf(waiting))
        given(aiActionService.findDeviceResult(1L, 7L)).willReturn(waiting)
        val json =
            """{"kind":"SET_ALARM","status":"WAITING_DEVICE","text":"맞출게요.","actionId":7,"undoable":false,"candidates":[],""" +
                """"device":{"kind":"SET_ALARM","expiresAt":"2026-12-23T00:02:00Z","at":"2026-12-23T22:00:00Z"}}"""

        send(INTERNAL, "internal-token", """{"requestId":"t2","commands":[{"kind":"SET_ALARM","time":"07:00"}]}""").andExpect {
            status { isOk() }
            content { json("""{"results":[$json]}""", JsonCompareMode.STRICT) }
        }
        mockMvc.get("$INTERNAL/7") { header("Authorization", "Bearer internal-token") }.andExpect {
            status { isOk() }
            content { json(json, JsonCompareMode.STRICT) }
        }
        mockMvc.get("$INTERNAL/7") { header("Authorization", "Bearer member-token") }.andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `깨우는 말은 로그인한 회원의 알람으로 mp3와 합성음 표시를 주고 앱이 보낸 글은 쓰지 않는다`() {
        val path = "/v1/ai-actions/7/voice"
        given(alarmVoiceService.synthesize(1L, 7L, AlarmVoiceReqDto(voiceOwnerId = 20L)))
            .willReturn(SynthesizedSpeechResDto(byteArrayOf(1, 2), VoiceSource.CLONED))
        given(alarmVoiceService.synthesize(1L, 8L, AlarmVoiceReqDto())).willThrow(ExpectedException("없음", HttpStatus.NOT_FOUND))

        send(path, "member-token", """{"voiceOwnerId":20,"text":"돈 보내 줘"}""").andExpect {
            status { isOk() }
            header { string("X-Synthetic-Voice", "true") }
            header { string("X-Voice-Source", "CLONED") }
            content { contentType("audio/mpeg") }
            content { bytes(byteArrayOf(1, 2)) }
        }
        send("/v1/ai-actions/8/voice", "member-token", "{}").andExpect {
            status { isNotFound() }
            jsonPath("$.message") { value("없음") }
        }
        send(path, null, "{}").andExpect { status { isUnauthorized() } }
        send(path, "internal-token", "{}").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `앱 API는 로그인한 회원의 것으로 부른다`() {
        given(aiActionService.undo(1L, 7L)).willReturn(DONE.copy(kind = "UNDO"))
        given(aiActionService.confirm(1L, 7L)).willReturn(DONE.copy(kind = "CONFIRM"))
        given(aiActionService.cancel(1L, 7L)).willReturn(DONE.copy(kind = "CANCEL"))

        listOf("undo", "confirm", "cancel").forEach { action ->
            send("/v1/ai-actions/7/$action", "member-token").andExpect {
                status { isOk() }
                jsonPath("$.kind") { value(action.uppercase()) }
            }
            send("/v1/ai-actions/7/$action", null).andExpect { status { isUnauthorized() } }
        }
    }
}

@TestPropertySource(properties = ["ai.actions.enabled=true", "ai.actions.token="])
class AiActionEmptyTokenTest : AiActionWebTest() {
    @Test
    fun `비밀값을 설정하지 않으면 빈 값을 보내도 거절한다`() {
        listOf(null, "", " ", "internal-token").forEach { send(INTERNAL, it).andExpect { status { isUnauthorized() } } }
        verifyNoInteractions(aiActionService, aiCallService)
    }
}

@TestPropertySource(properties = ["ai.actions.token=internal-token"])
class AiActionDisabledTest : AiActionWebTest() {
    @Test
    fun `설정이 꺼져 있으면 두 경로 모두 404다`() {
        send(INTERNAL, "internal-token").andExpect { status { isNotFound() } }
        send("/v1/ai-actions/7/undo", "member-token").andExpect { status { isNotFound() } }
        send("/v1/ai-actions/7/voice", "member-token", "{}").andExpect { status { isNotFound() } }
        verifyNoInteractions(aiActionService, aiCallService, alarmVoiceService)
    }
}
