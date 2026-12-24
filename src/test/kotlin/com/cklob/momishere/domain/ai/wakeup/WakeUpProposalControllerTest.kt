package com.cklob.momishere.domain.ai.wakeup

import com.cklob.momishere.domain.ai.action.ActionKind
import com.cklob.momishere.domain.ai.action.ActionResult
import com.cklob.momishere.domain.ai.action.ActionStatus
import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.action.DeviceCommand
import com.cklob.momishere.domain.auth.MemberRepository
import com.cklob.momishere.global.security.JwtProvider
import com.cklob.momishere.global.security.SecurityConfig
import org.junit.jupiter.api.BeforeEach
import org.mockito.BDDMockito.given
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.Instant
import java.time.LocalTime
import kotlin.test.Test

private const val PATH = "/v1/wake-up-proposals/5"

@WebMvcTest(WakeUpProposalController::class)
@Import(SecurityConfig::class)
abstract class WakeUpProposalWebTest {
    @Autowired
    protected lateinit var mockMvc: MockMvc

    @MockitoBean
    protected lateinit var service: WakeUpProposalService

    @MockitoBean
    protected lateinit var jwtProvider: JwtProvider

    @MockitoBean
    protected lateinit var memberRepository: MemberRepository

    @BeforeEach
    fun logIn() {
        given(jwtProvider.parseMemberId("member-token")).willReturn(1L)
        given(memberRepository.existsById(1L)).willReturn(true)
    }

    protected fun accept(body: String) =
        mockMvc.post("$PATH/accept") {
            header("Authorization", "Bearer member-token")
            contentType = MediaType.APPLICATION_JSON
            content = body
        }
}

@TestPropertySource(properties = ["ai.actions.enabled=true", "ai.actions.device=true"])
class WakeUpProposalControllerTest : WakeUpProposalWebTest() {
    @Test
    fun `바꾼 시각과 할 수 있는 일을 넘기고 폰이 할 일을 준다`() {
        val at = Instant.parse("2026-12-24T22:30:00Z")
        given(service.accept(1L, 5L, LocalTime.of(7, 30), setOf(DeviceCapability.ALARM)))
            .willReturn(
                ActionResult(
                    "SET_ALARM",
                    ActionStatus.WAITING_DEVICE,
                    "맞출게요.",
                    201L,
                    device = DeviceCommand(ActionKind.SET_ALARM, at = at),
                ),
            )

        accept("""{"time":"07:30","deviceCapabilities":["ALARM","LATER"]}""").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("WAITING_DEVICE") }
            jsonPath("$.actionId") { value(201) }
            jsonPath("$.device.at") { value("2026-12-24T22:30:00Z") }
        }
    }

    @Test
    fun `시각 형식이 틀리면 400이고 로그인하지 않으면 401이다`() {
        accept("""{"time":"7시 반","deviceCapabilities":["ALARM"]}""").andExpect { status { isBadRequest() } }
        mockMvc.get(PATH).andExpect { status { isUnauthorized() } }
        mockMvc.post("$PATH/decline").andExpect { status { isUnauthorized() } }
        verifyNoInteractions(service)
    }
}

@TestPropertySource(properties = ["ai.actions.enabled=true"])
class WakeUpProposalDisabledTest : WakeUpProposalWebTest() {
    @Test
    fun `폰 명령이 꺼져 있으면 404다`() {
        mockMvc.get(PATH) { header("Authorization", "Bearer member-token") }.andExpect { status { isNotFound() } }
        verifyNoInteractions(service)
    }
}
