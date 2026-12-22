package com.cklob.momishere.domain.calendar

import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import kotlin.test.Test

class WeatherControllerTest {
    private val calendarService = mock(CalendarService::class.java)
    private val objectMapper =
        ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(WeatherController(calendarService))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(MappingJackson2HttpMessageConverter(objectMapper))
            .build()

    @Test
    fun `지원 날씨 지역 목록 조회 시 code, sido, name 배열을 반환한다`() {
        given(calendarService.listWeatherRegions()).willReturn(
            listOf(
                WeatherRegionResDto(code = "서울 마포구", sido = "서울", name = "마포구"),
                WeatherRegionResDto(code = "경기 성남시", sido = "경기", name = "성남시"),
                WeatherRegionResDto(code = "강원", sido = "강원", name = "전체"),
            ),
        )

        mockMvc
            .perform(get("/v1/weather/regions"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].code").value("서울 마포구"))
            .andExpect(jsonPath("$[0].sido").value("서울"))
            .andExpect(jsonPath("$[0].name").value("마포구"))
            .andExpect(jsonPath("$[1].code").value("경기 성남시"))
            .andExpect(jsonPath("$[2].code").value("강원"))
            .andExpect(jsonPath("$[2].name").value("전체"))
    }
}
