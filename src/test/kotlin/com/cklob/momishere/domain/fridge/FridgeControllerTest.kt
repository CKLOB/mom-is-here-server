package com.cklob.momishere.domain.fridge

import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.core.MethodParameter
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import kotlin.test.Test

class FridgeControllerTest {
    private val fridgeService = mock(FridgeService::class.java)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(FridgeController(fridgeService))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(MappingJackson2HttpMessageConverter(ObjectMapper().findAndRegisterModules()))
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

    private fun recommend(body: String) =
        mockMvc.perform(post("/v1/fridge/recommendations").contentType(MediaType.APPLICATION_JSON).content(body))

    @Test
    fun `최대 조리 시간이 5분에서 1440분 사이가 아니면 추천하지 않고 400이다`() {
        listOf(4, 1441, 0, -10).forEach {
            recommend("""{"ingredients":["두부"],"maxCookMinutes":$it}""").andExpect(status().isBadRequest)
        }

        verifyNoInteractions(fridgeService)
    }

    @Test
    fun `최대 조리 시간의 양 끝 값을 받고 조리 시간을 내려준다`() {
        listOf(5, 1440).forEach { limit ->
            given(fridgeService.recommend(1L, listOf("두부"), emptyList(), limit)).willReturn(
                listOf(RecipeRecommendationResDto(RecipeSource.COMMON, null, "두부 부침", emptyList(), emptyList(), listOf("부친다"), 5)),
            )

            recommend("""{"ingredients":["두부"],"maxCookMinutes":$limit}""")
                .andExpect(status().isOk)
                .andExpect(jsonPath("$[0].cookMinutes").value(5))
        }
    }

    @Test
    fun `새 필드를 보내지 않는 앱은 시간 조건 없이 추천받는다`() {
        given(fridgeService.recommend(1L, listOf("두부"), emptyList(), null)).willReturn(
            listOf(RecipeRecommendationResDto(RecipeSource.COMMON, null, "두부 조림", emptyList(), emptyList(), listOf("조린다"))),
        )

        recommend("""{"ingredients":["두부"]}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].title").value("두부 조림"))
            .andExpect(jsonPath("$[0].cookMinutes").isEmpty)
            .andExpect(jsonPath("$[0].usedIngredients").isEmpty)
            .andExpect(jsonPath("$[0].unusedIngredients").isEmpty)
    }
}
