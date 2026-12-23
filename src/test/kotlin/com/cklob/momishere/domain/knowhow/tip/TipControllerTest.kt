package com.cklob.momishere.domain.knowhow.tip

import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.core.MethodParameter
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import java.time.LocalDateTime
import kotlin.test.Test

class TipControllerTest {
    private val tipService = mock(TipService::class.java)
    private val objectMapper =
        ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(TipController(tipService), TipReviewController(tipService))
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
    fun `내가 쓴 팁 목록 조회 시 페이지 형식으로 reviewStatus, hiddenReason, savedCount를 반환한다`() {
        val items =
            listOf(
                MyTipResDto(
                    id = 42L,
                    memberId = 1L,
                    title = "흰옷 얼룩 제거",
                    body = "과탄산소다에 담가 두세요.",
                    source = "살림 백과",
                    reviewStatus = TipReviewStatus.PUBLISHED,
                    unverified = false,
                    hiddenReason = null,
                    savedCount = 12L,
                    createdAt = LocalDateTime.of(2026, 12, 20, 9, 0),
                ),
                MyTipResDto(
                    id = 41L,
                    memberId = 1L,
                    title = "숨김 팁",
                    body = "내용",
                    source = null,
                    reviewStatus = TipReviewStatus.HIDDEN,
                    unverified = true,
                    hiddenReason = "홍보성 내용",
                    savedCount = 0L,
                    createdAt = LocalDateTime.of(2026, 12, 19, 18, 30),
                ),
            )
        given(tipService.queryMine(QueryMyTipCommand(memberId = 1L, reqDto = PageReqDto(page = 0, size = 10)))).willReturn(
            PageImpl(items, PageRequest.of(0, 10), 2),
        )

        mockMvc
            .perform(get("/v1/tips/mine").param("page", "0").param("size", "10"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[0].id").value(42))
            .andExpect(jsonPath("$.content[0].reviewStatus").value("PUBLISHED"))
            .andExpect(jsonPath("$.content[0].hiddenReason").isEmpty)
            .andExpect(jsonPath("$.content[0].savedCount").value(12))
            .andExpect(jsonPath("$.content[1].id").value(41))
            .andExpect(jsonPath("$.content[1].reviewStatus").value("HIDDEN"))
            .andExpect(jsonPath("$.content[1].hiddenReason").value("홍보성 내용"))
            .andExpect(jsonPath("$.content[1].savedCount").value(0))
            .andExpect(jsonPath("$.page.totalElements").value(2))
    }

    @Test
    fun `내가 쓴 팁 목록 조회에서 페이지 파라미터가 범위를 벗어나면 400을 반환한다`() {
        mockMvc
            .perform(get("/v1/tips/mine").param("page", "-1"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))

        mockMvc
            .perform(get("/v1/tips/mine").param("size", "101"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
    }

    @Test
    fun `팁 수정은 본문을 검증하고 고친 팁을 반환한다`() {
        val reqDto = CreateTipReqDto(title = "새 제목", body = "새 본문")
        given(tipService.update(UpdateTipCommand(tipId = 42L, memberId = 1L, reqDto = reqDto))).willReturn(
            Tip(memberId = 1L, title = "새 제목", body = "새 본문", source = null, id = 42L).toResDto(),
        )

        mockMvc
            .perform(
                put("/v1/tips/42").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(reqDto)),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.title").value("새 제목"))
            .andExpect(jsonPath("$.reviewStatus").value("PENDING"))

        mockMvc
            .perform(put("/v1/tips/42").contentType(MediaType.APPLICATION_JSON).content("""{"title":" ","body":"본문"}"""))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `본인 팁 삭제 시 204를 반환한다`() {
        mockMvc
            .perform(delete("/v1/tips/42"))
            .andExpect(status().isNoContent)

        verify(tipService).delete(TipMemberReqDto(tipId = 42L, memberId = 1L))
    }

    @Test
    fun `없는 팁이나 타인 팁 삭제 시 404를 반환한다`() {
        willThrow(ExpectedException("팁을 찾을 수 없습니다.", HttpStatus.NOT_FOUND))
            .given(tipService)
            .delete(TipMemberReqDto(tipId = 99L, memberId = 1L))

        mockMvc
            .perform(delete("/v1/tips/99"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
    }

    @Test
    fun `운영자 검토 API는 숨김 사유를 받아 서비스에 전달하고 응답에 반환한다`() {
        val reqDto = ReviewTipReqDto(status = TipReviewStatus.HIDDEN, unverified = null, hiddenReason = "부적절한 내용")
        given(tipService.review(ReviewTipCommand(tipId = 41L, reqDto = reqDto))).willReturn(
            TipResDto(
                id = 41L,
                memberId = 1L,
                title = "숨김 팁",
                body = "내용",
                source = null,
                reviewStatus = TipReviewStatus.HIDDEN,
                unverified = true,
                hiddenReason = "부적절한 내용",
                createdAt = LocalDateTime.of(2026, 12, 19, 18, 30),
            ),
        )

        mockMvc
            .perform(
                patch("/v1/admin/tips/41/review")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(reqDto)),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.reviewStatus").value("HIDDEN"))
            .andExpect(jsonPath("$.hiddenReason").value("부적절한 내용"))
    }
}
