package com.cklob.momishere.domain.notification

import com.cklob.momishere.global.exception.GlobalExceptionHandler
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.springframework.core.MethodParameter
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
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
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(NotificationController(notificationService))
            .setControllerAdvice(GlobalExceptionHandler())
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
}
