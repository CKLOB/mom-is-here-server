package com.cklob.momishere.domain.ai.websearch

import com.cklob.momishere.global.exception.GlobalExceptionHandler
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.core.MethodParameter
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import kotlin.test.Test

class WebSearchControllerTest {
    private val service = mock(WebSearchService::class.java)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(WebSearchController(service))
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
                    ): Any = 1L
                },
            ).build()

    @Test
    fun `로그인한 회원의 설정을 읽고 바꾼다`() {
        given(service.get(1L)).willReturn(WebSearchSettingResDto(enabled = true, available = true))
        given(service.update(1L, false)).willReturn(WebSearchSettingResDto(enabled = false, available = true))

        mockMvc
            .perform(get("/v1/ai/web-search").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk)
            .andExpect(content().string("""{"enabled":true,"available":true}"""))
        mockMvc
            .perform(
                put("/v1/ai/web-search")
                    .accept(MediaType.APPLICATION_JSON)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"enabled":false}"""),
            ).andExpect(status().isOk)
            .andExpect(content().string("""{"enabled":false,"available":true}"""))
    }

    @Test
    fun `enabled가 없으면 400이고 설정을 바꾸지 않는다`() {
        mockMvc
            .perform(put("/v1/ai/web-search").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isBadRequest)

        verifyNoInteractions(service)
    }
}
