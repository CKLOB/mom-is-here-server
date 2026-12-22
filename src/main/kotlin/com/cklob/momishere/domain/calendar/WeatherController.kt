package com.cklob.momishere.domain.calendar

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "캘린더·날씨")
@RestController
@RequestMapping("/v1/weather")
class WeatherController(
    private val calendarService: CalendarService,
) {
    @Operation(
        summary = "지원 날씨 지역 목록 조회",
        description = "날씨 설정(regionCode)에 사용할 수 있는 구·군 및 시·도 지역 목록을 돌려줍니다.",
    )
    @GetMapping("/regions")
    fun listRegions(): List<WeatherRegionResDto> = calendarService.listWeatherRegions()
}
