package com.cklob.momishere.domain.shopping

import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.core.MethodParameter
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import java.time.Instant
import kotlin.test.Test

class ShoppingControllerTest {
    private val shoppingService = mock(ShoppingService::class.java)
    private val objectMapper =
        ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(ShoppingController(shoppingService))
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
                    ): Any = 1L
                },
            ).build()

    @Test
    fun `재료 보유 확인 후보 목록을 반환한다`() {
        given(shoppingService.listPantrySuggestions(1L)).willReturn(
            listOf(
                PantrySuggestionResDto(
                    name = "김치",
                    reason = "김치찌개에 필요해요",
                    relatedRecipeId = null,
                ),
                PantrySuggestionResDto(
                    name = "참기름",
                    reason = "지난달 구매 · 남았을까요?",
                    relatedRecipeId = null,
                ),
            ),
        )

        mockMvc
            .perform(get("/v1/shopping/pantry-suggestions"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].name").value("김치"))
            .andExpect(jsonPath("$[0].reason").value("김치찌개에 필요해요"))
            .andExpect(jsonPath("$[0].relatedRecipeId").doesNotExist())
            .andExpect(jsonPath("$[1].name").value("참기름"))
            .andExpect(jsonPath("$[1].reason").value("지난달 구매 · 남았을까요?"))
    }

    @Test
    fun `새 필드를 보내지 않는 앱의 보유 물품 추가를 그대로 받는다`() {
        given(shoppingService.addOwnedItem(1L, CreateOwnedItemReqDto("두부"))).willReturn(
            OwnedItemResDto(3L, "두부", Instant.EPOCH, category = ItemCategory.FOOD),
        )

        mockMvc
            .perform(post("/v1/shopping/owned-items").contentType(MediaType.APPLICATION_JSON).content("""{"name":"두부"}"""))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(3))
            .andExpect(jsonPath("$.category").value("FOOD"))
    }
}
