package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.core.MethodParameter
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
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
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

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

    @Test
    fun `일정 전달 시 externalId를 포함해 201로 응답한다`() {
        val req =
            CreateCalendarEventReqDto(
                title = "치과 예약",
                startAt = Instant.parse("2026-12-04T05:00:00Z"),
                endAt = Instant.parse("2026-12-04T06:00:00Z"),
                externalId = "device-event-10",
            )
        given(calendarService.addEvent(1L, req)).willReturn(
            CalendarEventResDto(
                id = 10L,
                title = "치과 예약",
                startAt = req.startAt,
                endAt = req.endAt,
                externalId = "device-event-10",
            ),
        )

        mockMvc
            .perform(
                post("/v1/calendar/events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(req)),
            ).andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(10))
            .andExpect(jsonPath("$.title").value("치과 예약"))
            .andExpect(jsonPath("$.externalId").value("device-event-10"))
    }

    @Test
    fun `완료한 일정도 예전 응답의 모양은 그대로다`() {
        val event = CalendarEventResDto(10L, "치과", Instant.EPOCH, Instant.EPOCH, completedAt = Instant.EPOCH)

        val json = objectMapper.valueToTree<JsonNode>(event)

        assertEquals(
            setOf("id", "title", "startAt", "endAt", "externalId", "allDay", "location", "source"),
            json.fieldNames().asSequence().toSet(),
        )
        assertEquals(event.copy(completedAt = null), objectMapper.treeToValue(json, CalendarEventResDto::class.java))
    }

    @Test
    fun `externalId가 255자를 초과하면 400을 반환한다`() {
        val req =
            CreateCalendarEventReqDto(
                title = "치과 예약",
                startAt = Instant.parse("2026-12-04T05:00:00Z"),
                endAt = Instant.parse("2026-12-04T06:00:00Z"),
                externalId = "a".repeat(256),
            )

        mockMvc
            .perform(
                post("/v1/calendar/events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(req)),
            ).andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
    }

    @Test
    fun `예전 앱처럼 제목과 시각만 보내도 일정을 받는다`() {
        val start = Instant.parse("2026-12-04T05:00:00Z")
        val end = Instant.parse("2026-12-04T06:00:00Z")
        given(calendarService.addEvent(1L, CreateCalendarEventReqDto("치과", start, end)))
            .willReturn(CalendarEventResDto(10L, "치과", start, end, source = CalendarEventSource.MANUAL))

        mockMvc
            .perform(
                post("/v1/calendar/events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"title":"치과","startAt":"$start","endAt":"$end"}"""),
            ).andExpect(status().isCreated)
            .andExpect(jsonPath("$.allDay").value(false))
            .andExpect(jsonPath("$.source").value("MANUAL"))
    }

    @Test
    fun `일정을 수정하면 바뀐 일정을 돌려주고 장소가 100자를 넘으면 400이다`() {
        val start = Instant.parse("2026-12-04T05:00:00Z")
        val req = UpdateCalendarEventReqDto("여행", start, start.plusSeconds(86_400), allDay = true, location = "부산역")
        given(calendarService.updateEvent(1L, 10L, req)).willReturn(
            CalendarEventResDto(10L, "여행", start, req.endAt, null, true, "부산역", CalendarEventSource.MANUAL),
        )

        fun update(body: UpdateCalendarEventReqDto) =
            mockMvc.perform(
                put("/v1/calendar/events/10").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)),
            )
        update(req)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.allDay").value(true))
            .andExpect(jsonPath("$.location").value("부산역"))
        update(req.copy(location = "가".repeat(101))).andExpect(status().isBadRequest)
    }

    @Test
    fun `일정 삭제 시 204를 반환한다`() {
        mockMvc
            .perform(delete("/v1/calendar/events/10"))
            .andExpect(status().isNoContent)

        verify(calendarService).deleteEvent(1L, 10L)
    }

    @Test
    fun `일정이 없거나 본인 일정이 아니면 삭제 시 404를 반환한다`() {
        willThrow(ExpectedException("일정을 찾을 수 없습니다.", HttpStatus.NOT_FOUND))
            .given(calendarService)
            .deleteEvent(1L, 999L)

        mockMvc
            .perform(delete("/v1/calendar/events/999"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
    }
}
