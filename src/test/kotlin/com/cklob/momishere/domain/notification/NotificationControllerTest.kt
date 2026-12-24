package com.cklob.momishere.domain.notification

import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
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
import kotlin.test.Test

class NotificationControllerTest {
    private val notificationService = mock(NotificationService::class.java)
    private var authenticatedMemberId: Long = 1L
    private val objectMapper =
        ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(NotificationController(notificationService))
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
    fun `같은 디바이스 토큰을 연속 두 번 등록해도 둘 다 201을 반환한다`() {
        val body = """{"token":"fcm-token-1","platform":"IOS"}"""

        mockMvc
            .perform(
                post("/v1/notifications/device-tokens")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body),
            ).andExpect(status().isCreated)

        mockMvc
            .perform(
                post("/v1/notifications/device-tokens")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body),
            ).andExpect(status().isCreated)

        verify(notificationService, times(2)).registerDeviceToken(
            1L,
            RegisterDeviceTokenReqDto(token = "fcm-token-1", platform = Platform.IOS),
        )
    }

    @Test
    fun `알림 설정 조회 응답에 careEnabled와 familyEnabled가 포함된다`() {
        given(notificationService.getSetting(1L)).willReturn(
            NotificationSettingResDto(
                enabled = true,
                intensity = NotificationIntensity.MEDIUM,
                quietHoursStart = null,
                quietHoursEnd = null,
                snoozeUntil = null,
                careEnabled = false,
                familyEnabled = true,
                eventReminderEnabled = true,
                wakeUpProposalEnabled = false,
            ),
        )

        mockMvc
            .perform(get("/v1/notifications/settings"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.enabled").value(true))
            .andExpect(jsonPath("$.careEnabled").value(false))
            .andExpect(jsonPath("$.familyEnabled").value(true))
            .andExpect(jsonPath("$.eventReminderEnabled").value(true))
            .andExpect(jsonPath("$.wakeUpProposalEnabled").value(false))
    }

    @Test
    fun `알림 설정 변경에서 종류별 필드를 생략하면 null로 전달된다`() {
        val expectedReq =
            UpdateNotificationSettingReqDto(
                enabled = true,
                intensity = NotificationIntensity.HIGH,
                quietHoursStart = null,
                quietHoursEnd = null,
                careEnabled = null,
                familyEnabled = null,
            )
        given(notificationService.updateSetting(1L, expectedReq)).willReturn(
            NotificationSettingResDto(
                enabled = true,
                intensity = NotificationIntensity.HIGH,
                quietHoursStart = null,
                quietHoursEnd = null,
                snoozeUntil = null,
                careEnabled = false,
                familyEnabled = true,
                eventReminderEnabled = true,
                wakeUpProposalEnabled = false,
            ),
        )

        mockMvc
            .perform(
                put("/v1/notifications/settings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"enabled":true,"intensity":"HIGH"}"""),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.careEnabled").value(false))
            .andExpect(jsonPath("$.familyEnabled").value(true))

        verify(notificationService).updateSetting(1L, expectedReq)
    }
}
