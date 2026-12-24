package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.context.LifeContextService
import com.cklob.momishere.domain.auth.MemberRepository
import com.cklob.momishere.global.ai.client.models.LifeLookup
import com.cklob.momishere.global.ai.client.models.LifeRecords
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.security.JwtProvider
import com.cklob.momishere.global.security.SecurityConfig
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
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
import org.springframework.test.web.servlet.post
import kotlin.test.Test

private const val QUESTION = "엄마가 올린 소식 있어?"

@WebMvcTest(CallLookupController::class)
@Import(SecurityConfig::class)
abstract class CallLookupWebTest {
    @Autowired
    protected lateinit var mockMvc: MockMvc

    @MockitoBean
    protected lateinit var aiCallService: AiCallService

    @MockitoBean
    protected lateinit var lifeContextService: LifeContextService

    @MockitoBean
    protected lateinit var callMemoService: CallMemoService

    @MockitoBean
    protected lateinit var jwtProvider: JwtProvider

    @MockitoBean
    protected lateinit var memberRepository: MemberRepository

    protected fun send(
        token: String?,
        body: String = """{"question":"$QUESTION","memberId":99}""",
    ): ResultActionsDsl =
        mockMvc.post("/internal/ai-calls/10/lookup") {
            token?.let { header("Authorization", "Bearer $it") }
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    protected fun givenLookup(lookup: LifeLookup?) {
        given(aiCallService.findOngoingMemberId(10L)).willReturn(1L)
        given(lifeContextService.lookUp(1L, QUESTION, null, mutableSetOf())).willAnswer {
            it.getArgument<MutableSet<Long>>(3) += 0L
            lookup
        }
    }
}

@TestPropertySource(properties = ["ai.records.enabled=true", "ai.actions.token=internal-token"])
class CallLookupControllerTest : CallLookupWebTest() {
    @Test
    fun `회원은 진행 중인 통화에서 찾고 근거를 통화 요약에 남긴 뒤 답한다`() {
        givenLookup(LifeLookup(records = listOf(LifeRecords("받은 소식", listOf("김장했다"), byOthers = true))))

        send("internal-token").andExpect {
            status { isOk() }
            content { json("""{"lookup":{"records":[{"title":"받은 소식","items":["김장했다"],"byOthers":true}]}}""") }
        }
        verify(callMemoService).addFamilyItemIds(10L, setOf(0L))
    }

    @Test
    fun `근거를 남기지 못하면 기록을 주지 않는다`() {
        givenLookup(LifeLookup(records = emptyList()))
        willThrow(ExpectedException("down", HttpStatus.SERVICE_UNAVAILABLE)).given(callMemoService).addFamilyItemIds(10L, setOf(0L))

        send("internal-token").andExpect { status { isServiceUnavailable() } }
    }

    @Test
    fun `찾을 것이 없으면 lookup이 null이다`() {
        given(aiCallService.findOngoingMemberId(10L)).willReturn(1L)

        send("internal-token").andExpect {
            status { isOk() }
            content { json("""{"lookup":null}""", JsonCompareMode.STRICT) }
        }
    }

    @Test
    fun `비밀값이 틀리면 401, 끝난 통화면 404, 말이 없거나 길면 400이다`() {
        listOf(null, "wrong").forEach { send(it).andExpect { status { isUnauthorized() } } }
        send("internal-token", """{"question":" "}""").andExpect { status { isBadRequest() } }
        send("internal-token", """{"question":"${"가".repeat(1001)}"}""").andExpect { status { isBadRequest() } }
        given(aiCallService.findOngoingMemberId(10L)).willThrow(ExpectedException("진행 중인 통화가 아닙니다.", HttpStatus.NOT_FOUND))
        send("internal-token").andExpect { status { isNotFound() } }
        verifyNoInteractions(lifeContextService, callMemoService)
    }
}

@TestPropertySource(properties = ["ai.actions.token=internal-token"])
class CallLookupDisabledTest : CallLookupWebTest() {
    @Test
    fun `설정이 꺼져 있으면 404다`() {
        send("internal-token").andExpect { status { isNotFound() } }
        verifyNoInteractions(aiCallService, lifeContextService)
    }
}
