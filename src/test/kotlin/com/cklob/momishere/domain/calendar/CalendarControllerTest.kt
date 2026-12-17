package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.core.MethodParameter
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test

class CalendarControllerTest {
    private val calendarService = mock(CalendarService::class.java)
    private val objectMapper =
        ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(CalendarController(calendarService))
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
    fun `월간 캘린더 조회 시 날짜를 yyyy-MM-dd 형식으로 응답한다`() {
        given(calendarService.getMonth(1L, CalendarMonthReqDto(year = 2026, month = 12))).willReturn(
            CalendarMonthResDto(
                year = 2026,
                month = 12,
                calendarIntegrated = true,
                days =
                    listOf(
                        CalendarDayResDto(
                            date = LocalDate.of(2026, 12, 4),
                            events =
                                listOf(
                                    CalendarEventResDto(
                                        id = 10L,
                                        title = "치과 예약",
                                        startAt = Instant.parse("2026-12-04T05:00:00Z"),
                                        endAt = Instant.parse("2026-12-04T06:00:00Z"),
                                    ),
                                ),
                            chores =
                                listOf(
                                    CalendarChoreResDto(
                                        routineId = 3L,
                                        title = "빨래",
                                        dueDate = LocalDate.of(2026, 12, 4),
                                        cycleDays = 7,
                                        category = RoutineCategory.LAUNDRY,
                                    ),
                                ),
                        ),
                    ),
            ),
        )

        mockMvc
            .perform(get("/v1/calendar/month").param("year", "2026").param("month", "12"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.year").value(2026))
            .andExpect(jsonPath("$.month").value(12))
            .andExpect(jsonPath("$.calendarIntegrated").value(true))
            .andExpect(jsonPath("$.days[0].date").value("2026-12-04"))
            .andExpect(jsonPath("$.days[0].events[0].id").value(10))
            .andExpect(jsonPath("$.days[0].chores[0].routineId").value(3))
            .andExpect(jsonPath("$.days[0].chores[0].dueDate").value("2026-12-04"))
    }

    @Test
    fun `month가 1에서 12 범위를 벗어나면 400을 반환한다`() {
        mockMvc
            .perform(get("/v1/calendar/month").param("year", "2026").param("month", "13"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
    }

    @Test
    fun `필수 쿼리 파라미터가 누락되면 400을 반환한다`() {
        mockMvc
            .perform(get("/v1/calendar/month").param("year", "2026"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
    }
}
