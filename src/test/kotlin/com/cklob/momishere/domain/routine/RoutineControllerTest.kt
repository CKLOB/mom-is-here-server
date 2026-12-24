package com.cklob.momishere.domain.routine

import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.pattern.CycleSuggestionResDto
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test

class RoutineControllerTest {
    private val routineService = mock(RoutineService::class.java)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(RoutineController(routineService))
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
    fun `반복의 시각과 장소는 예전 응답에 넣지 않는다`() {
        val timed = routineRes(cycleDays = 3).copy(repeatTime = LocalTime.of(20, 0), location = "1층")
        given(routineService.listRoutines(1L)).willReturn(listOf(timed))

        mockMvc
            .perform(get("/v1/routines"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].name").exists())
            .andExpect(jsonPath("$[0].repeatTime").doesNotExist())
            .andExpect(jsonPath("$[0].location").doesNotExist())
    }

    @Test
    fun `이미 나간 앱의 생성 요청을 그대로 받고 기존 필드를 유지한다`() {
        given(routineService.createRoutine(1L, CreateRoutineReqDto("빨래", RoutineCategory.LAUNDRY, 7))).willReturn(
            routineRes(cycleDays = 7).copy(cycleSuggestion = CycleSuggestionResDto(7, 5, 3)),
        )

        mockMvc
            .perform(
                post("/v1/routines")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"빨래","category":"LAUNDRY","initialCycleDays":7}"""),
            ).andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(3))
            .andExpect(jsonPath("$.cycleDays").value(7))
            .andExpect(jsonPath("$.source").value("OBSERVED"))
            .andExpect(jsonPath("$.nextDueAt").value("2026-12-25T09:00:00Z"))
            .andExpect(jsonPath("$.weekdays").isEmpty)
            .andExpect(jsonPath("$.notificationEnabled").value(true))
            .andExpect(jsonPath("$.cycleSuggestion.suggestedCycleDays").value(5))
            .andExpect(jsonPath("$.cycleSuggestion.intervalCount").value(3))
    }

    @Test
    fun `한 번만 할 일은 dueOn으로 만들고 oneTime으로 알려준다`() {
        val reqDto = CreateRoutineReqDto("세탁소 들르기", RoutineCategory.OTHER, dueOn = LocalDate.of(2026, 12, 24))
        given(routineService.createRoutine(1L, reqDto)).willReturn(routineRes(cycleDays = null).copy(oneTime = true))

        mockMvc
            .perform(
                post("/v1/routines")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"세탁소 들르기","category":"OTHER","dueOn":"2026-12-24"}"""),
            ).andExpect(status().isCreated)
            .andExpect(jsonPath("$.oneTime").value(true))
            .andExpect(jsonPath("$.cycleDays").isEmpty)
    }

    @Test
    fun `요일은 영어 이름 배열로 주고받는다`() {
        val weekdays = setOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY)
        given(routineService.updateRoutine(1L, 3L, UpdateRoutineReqDto(weekdays = weekdays))).willReturn(
            routineRes(cycleDays = null).copy(weekdays = weekdays.toList()),
        )

        mockMvc
            .perform(
                patch("/v1/routines/3").contentType(MediaType.APPLICATION_JSON).content("""{"weekdays":["TUESDAY","FRIDAY"]}"""),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.weekdays[0]").value("TUESDAY"))
            .andExpect(jsonPath("$.weekdays[1]").value("FRIDAY"))
    }

    @Test
    fun `빈 이름과 0일 주기는 400이다`() {
        listOf("""{"name":" "}""", """{"cycleDays":0}""").forEach {
            mockMvc
                .perform(patch("/v1/routines/3").contentType(MediaType.APPLICATION_JSON).content(it))
                .andExpect(status().isBadRequest)
        }
        verifyNoInteractions(routineService)
    }

    @Test
    fun `요일 목록이 비었거나 null이 섞이면 생성과 수정 모두 400이다`() {
        listOf("[]", "[null]", """["FRIDAY",null]""").forEach { weekdays ->
            mockMvc
                .perform(
                    post("/v1/routines")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""{"name":"분리수거","category":"RECYCLING","weekdays":$weekdays}"""),
                ).andExpect(status().isBadRequest)
            mockMvc
                .perform(patch("/v1/routines/3").contentType(MediaType.APPLICATION_JSON).content("""{"weekdays":$weekdays}"""))
                .andExpect(status().isBadRequest)
        }
        verifyNoInteractions(routineService)
    }

    @Test
    fun `미루는 일수는 1일부터 365일까지다`() {
        listOf(0, 366).forEach {
            mockMvc
                .perform(post("/v1/routines/3/postpone").contentType(MediaType.APPLICATION_JSON).content("""{"days":$it}"""))
                .andExpect(status().isBadRequest)
        }
        verifyNoInteractions(routineService)
    }

    private fun routineRes(cycleDays: Int?) =
        RoutineResDto(
            id = 3L,
            name = "빨래",
            category = RoutineCategory.LAUNDRY,
            cycleDays = cycleDays,
            source = CycleSource.OBSERVED,
            lastCompletedAt = null,
            nextDueAt = Instant.parse("2026-12-25T09:00:00Z"),
            createdAt = Instant.parse("2026-01-01T00:00:00Z"),
        )
}
