package com.cklob.momishere.domain.schedule

import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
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
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test

class ScheduleControllerTest {
    private val scheduleService = mock(ScheduleService::class.java)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(ScheduleController(scheduleService))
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
    fun `기간의 일정을 날짜와 kind가 있는 한 목록으로 응답한다`() {
        val today = LocalDate.of(2026, 12, 24)
        given(scheduleService.listSchedules(1L, ScheduleListReqDto(today, today))).willReturn(
            ScheduleListResDto(calendarIntegrated = true, schedules = listOf(EVENT, REPEAT)),
        )

        mockMvc
            .perform(get("/v1/schedules?from=2026-12-24&to=2026-12-24"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.calendarIntegrated").value(true))
            .andExpect(jsonPath("$.schedules[0].kind").value("EVENT"))
            .andExpect(jsonPath("$.schedules[0].date").value("2026-12-24"))
            .andExpect(jsonPath("$.schedules[0].startAt").value("2026-12-24T05:00:00Z"))
            .andExpect(jsonPath("$.schedules[0].completedToday").isEmpty)
            .andExpect(jsonPath("$.schedules[1].kind").value("REPEAT"))
            .andExpect(jsonPath("$.schedules[1].startAt").isEmpty)
            .andExpect(jsonPath("$.schedules[1].weekdays[0]").value("THURSDAY"))
            .andExpect(jsonPath("$.schedules[1].completedToday").value(false))
    }

    @Test
    fun `기간이 없거나 날짜 형식이 아니면 400이다`() {
        listOf("", "?from=2026-12-24", "?from=2026-12-24&to=12/25").forEach {
            mockMvc.perform(get("/v1/schedules$it")).andExpect(status().isBadRequest)
        }
        verifyNoInteractions(scheduleService)
    }

    @Test
    fun `추가하면 201이고 빈 제목과 모르는 반복과 0일 주기와 빈 요일은 400이다`() {
        val req = SaveScheduleReqDto("분리수거", ScheduleRepeat.WEEKDAYS, weekdays = setOf(DayOfWeek.THURSDAY))
        given(scheduleService.createSchedule(1L, req)).willReturn(REPEAT)

        fun create(body: String) = mockMvc.perform(post("/v1/schedules").contentType(MediaType.APPLICATION_JSON).content(body))
        create("""{"title":"분리수거","repeat":"WEEKDAYS","weekdays":["THURSDAY"]}""")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(3))
        listOf(
            """{"title":" ","repeat":"CYCLE","cycleDays":3}""",
            """{"title":"빨래","cycleDays":3}""",
            """{"title":"빨래","repeat":"MONTHLY"}""",
            """{"title":"빨래","repeat":"CYCLE","cycleDays":0}""",
            """{"title":"빨래","repeat":"WEEKDAYS","weekdays":[]}""",
            """{"title":"빨래","repeat":"WEEKDAYS","weekdays":[null]}""",
        ).forEach { create(it).andExpect(status().isBadRequest) }
        verify(scheduleService).createSchedule(1L, req)
    }

    @Test
    fun `반복 시각은 HH시 mm분으로 주고받고 다른 형식은 400이다`() {
        val time = LocalTime.of(20, 0)
        val req = SaveScheduleReqDto("분리수거", ScheduleRepeat.CYCLE, cycleDays = 3, repeatTime = time, location = "1층")
        given(scheduleService.createSchedule(1L, req)).willReturn(REPEAT.copy(repeatTime = time, location = "1층"))

        fun create(
            repeatTime: String,
            location: String = "1층",
        ) = mockMvc.perform(
            post("/v1/schedules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"title":"분리수거","repeat":"CYCLE","cycleDays":3,"repeatTime":$repeatTime,"location":"$location"}"""),
        )
        create("\"20:00\"")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.repeatTime").value("20:00"))
            .andExpect(jsonPath("$.location").value("1층"))
            .andExpect(jsonPath("$.startAt").isEmpty)
        listOf("\"24:00\"", "\"25:00\"", "\"8:00\"", "\"20:00:30\"", "\"2026-12-24T11:00:00Z\"", "20").forEach {
            create(it).andExpect(status().isBadRequest)
        }
        create("null", "가".repeat(101)).andExpect(status().isBadRequest)
        verify(scheduleService).createSchedule(1L, req)
    }

    @Test
    fun `kind와 id로 고치고 지우며 모르는 kind는 400이고 없으면 404다`() {
        val req = SaveScheduleReqDto("치과", ScheduleRepeat.NONE, EVENT.startAt, EVENT.endAt)
        given(scheduleService.updateSchedule(1L, ScheduleKind.EVENT, 3L, req)).willReturn(EVENT)
        given(scheduleService.updateSchedule(1L, ScheduleKind.REPEAT, 9L, req))
            .willThrow(ExpectedException("일정을 찾을 수 없습니다.", HttpStatus.NOT_FOUND))
        val body = """{"title":"치과","repeat":"NONE","startAt":"2026-12-24T05:00:00Z","endAt":"2026-12-24T06:00:00Z"}"""

        fun update(path: String) = mockMvc.perform(put("/v1/schedules/$path").contentType(MediaType.APPLICATION_JSON).content(body))
        update("EVENT/3").andExpect(status().isOk).andExpect(jsonPath("$.title").value("치과"))
        update("REPEAT/9").andExpect(status().isNotFound).andExpect(jsonPath("$.message").value("일정을 찾을 수 없습니다."))
        update("TASK/3").andExpect(status().isBadRequest)

        mockMvc.perform(delete("/v1/schedules/REPEAT/3")).andExpect(status().isNoContent)
        verify(scheduleService).deleteSchedule(1L, ScheduleKind.REPEAT, 3L)
    }

    @Test
    fun `완료와 취소는 바뀐 일정을 돌려주고 없으면 404다`() {
        val completedAt = Instant.parse("2026-12-24T06:10:00Z")
        given(scheduleService.completeSchedule(1L, ScheduleKind.EVENT, 3L)).willReturn(EVENT.copy(completedAt = completedAt))
        given(scheduleService.cancelCompletion(1L, ScheduleKind.EVENT, 3L)).willReturn(EVENT)
        given(scheduleService.completeSchedule(1L, ScheduleKind.EVENT, 9L))
            .willThrow(ExpectedException("일정을 찾을 수 없습니다.", HttpStatus.NOT_FOUND))

        mockMvc
            .perform(post("/v1/schedules/EVENT/3/complete"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.completedAt").value("2026-12-24T06:10:00Z"))
            .andExpect(jsonPath("$.completedToday").isEmpty)
        mockMvc
            .perform(delete("/v1/schedules/EVENT/3/complete"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.completedAt").isEmpty)
        mockMvc.perform(post("/v1/schedules/EVENT/9/complete")).andExpect(status().isNotFound)
        mockMvc.perform(post("/v1/schedules/TASK/3/complete")).andExpect(status().isBadRequest)
    }

    private companion object {
        val EVENT =
            ScheduleResDto(
                id = 3L,
                kind = ScheduleKind.EVENT,
                title = "치과",
                date = LocalDate.of(2026, 12, 24),
                startAt = Instant.parse("2026-12-24T05:00:00Z"),
                endAt = Instant.parse("2026-12-24T06:00:00Z"),
                allDay = false,
                repeat = ScheduleRepeat.NONE,
            )
        val REPEAT =
            ScheduleResDto(
                id = 3L,
                kind = ScheduleKind.REPEAT,
                title = "분리수거",
                date = LocalDate.of(2026, 12, 24),
                allDay = true,
                repeat = ScheduleRepeat.WEEKDAYS,
                weekdays = listOf(DayOfWeek.THURSDAY),
                completedToday = false,
            )
    }
}
