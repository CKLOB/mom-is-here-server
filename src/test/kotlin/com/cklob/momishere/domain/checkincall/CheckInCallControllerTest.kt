package com.cklob.momishere.domain.checkincall

import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.core.MethodParameter
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import java.time.Instant
import java.time.LocalTime
import kotlin.test.Test

class CheckInCallControllerTest {
    private val checkInCallService = mock(CheckInCallService::class.java)
    private var authenticatedMemberId: Long = 1L
    private val objectMapper =
        ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(CheckInCallController(checkInCallService))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(MappingJackson2HttpMessageConverter(objectMapper))
            .setCustomArgumentResolvers(
                object : HandlerMethodArgumentResolver {
                    override fun supportsParameter(parameter: MethodParameter): Boolean =
                        parameter.hasParameterAnnotation(AuthenticationPrincipal::class.java)

                    override fun resolveArgument(
                        parameter: MethodParameter,
                        mavContainer: ModelAndViewContainer?,
                        webRequest: NativeWebRequest,
                        binderFactory: WebDataBinderFactory?,
                    ): Any = authenticatedMemberId
                },
            ).build()

    @Test
    fun `안부 전화 설정을 조회한다`() {
        given(checkInCallService.getSetting(1L)).willReturn(
            CheckInCallSettingResDto(
                enabled = false,
                frequency = CheckInCallFrequency.DAILY,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(20, 0),
                quietHoursStart = null,
                quietHoursEnd = null,
                snoozeUntil = null,
            ),
        )

        mockMvc
            .perform(get("/v1/check-in-calls/settings"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.enabled").value(false))
            .andExpect(jsonPath("$.frequency").value("DAILY"))
    }

    @Test
    fun `안부 전화 설정 변경 시 필수 필드가 빠지면 400을 반환한다`() {
        mockMvc
            .perform(
                put("/v1/check-in-calls/settings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"enabled":true}"""),
            ).andExpect(status().isBadRequest)
    }

    @Test
    fun `안부 전화 거절 API를 호출하면 200과 DECLINED 상태를 반환한다`() {
        val now = Instant.parse("2026-12-21T05:00:00Z")
        given(checkInCallService.decline(1L, 42L)).willReturn(
            CheckInCallResDto(
                id = 42L,
                status = CheckInCallStatus.DECLINED,
                scheduledAt = now,
                aiCallId = null,
                respondedAt = now.plusSeconds(5),
            ),
        )

        mockMvc
            .perform(post("/v1/check-in-calls/42/decline"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(42))
            .andExpect(jsonPath("$.status").value("DECLINED"))

        verify(checkInCallService).decline(1L, 42L)
    }

    @Test
    fun `테스트 발신은 요청 값과 상관없이 로그인한 본인에게만 건다`() {
        val now = Instant.parse("2026-12-21T05:00:00Z")
        given(checkInCallService.dispatchTestCheckInCall(1L)).willReturn(
            CheckInCallResDto(id = 43L, status = CheckInCallStatus.REQUESTED, scheduledAt = now, aiCallId = null, respondedAt = null),
        )

        mockMvc
            .perform(
                post("/v1/check-in-calls/test")
                    .param("memberId", "2")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"memberId":2}"""),
            ).andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(43))
            .andExpect(jsonPath("$.status").value("REQUESTED"))

        verify(checkInCallService).dispatchTestCheckInCall(1L)
    }
}
