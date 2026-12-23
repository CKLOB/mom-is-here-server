package com.cklob.momishere.domain.lifepattern

import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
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
import java.time.LocalDate
import kotlin.test.Test

class LifePatternControllerTest {
    private val service = mock(LifePatternService::class.java)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(LifePatternController(service))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(
                    ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS),
                ),
            ).setCustomArgumentResolvers(
                object : HandlerMethodArgumentResolver {
                    override fun supportsParameter(parameter: MethodParameter): Boolean =
                        parameter.hasParameterAnnotation(AuthenticationPrincipal::class.java)

                    override fun resolveArgument(
                        parameter: MethodParameter,
                        mavContainer: ModelAndViewContainer?,
                        webRequest: NativeWebRequest,
                        binderFactory: WebDataBinderFactory?,
                    ): Any = 1L
                },
            ).build()

    @Test
    fun `로그인한 회원의 분석을 돌려준다`() {
        given(service.getLifePattern(1L)).willReturn(
            LifePatternResDto(
                enabled = true,
                calendarIntegrated = true,
                busyDay = BusyDayResDto(LocalDate.of(2026, 12, 24), 4, busy = true),
            ),
        )

        mockMvc
            .perform(get("/v1/life-patterns"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.enabled").value(true))
            .andExpect(jsonPath("$.busyDay.date").value("2026-12-24"))
            .andExpect(jsonPath("$.busyDay.eventCount").value(4))
            .andExpect(jsonPath("$.suggestion").isEmpty)
    }

    @Test
    fun `값이 빠지거나 null이면 분석을 끄지 않고 400이다`() {
        listOf("{}", """{"enabled":null}""").forEach {
            mockMvc
                .perform(put("/v1/life-patterns/setting").contentType(MediaType.APPLICATION_JSON).content(it))
                .andExpect(status().isBadRequest)
        }
        listOf("{}", """{"routineId":null}""").forEach {
            mockMvc
                .perform(post("/v1/life-patterns/busy-day/accept").contentType(MediaType.APPLICATION_JSON).content(it))
                .andExpect(status().isBadRequest)
        }
        listOf("accept", "reject").forEach { answer ->
            listOf("{}", """{"purchaseId":null}""").forEach {
                mockMvc
                    .perform(post("/v1/life-patterns/repurchase/$answer").contentType(MediaType.APPLICATION_JSON).content(it))
                    .andExpect(status().isBadRequest)
            }
        }
        verifyNoInteractions(service)
    }
}
