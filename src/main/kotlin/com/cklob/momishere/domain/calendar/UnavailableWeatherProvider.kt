package com.cklob.momishere.domain.calendar

import org.springframework.stereotype.Component

/**
 * 실제 날씨 API 자격 증명이 없는 동안 쓰는 기본 구현. 항상 조회 불가로 응답한다.
 * 자격 증명이 준비되면 WeatherProvider 구현을 추가하고 이 빈을 대체한다 (docs/adr/0004-calendar-weather-integration.md).
 */
@Component
class UnavailableWeatherProvider : WeatherProvider {
    override fun getForecast(regionCode: String): WeatherForecast? = null
}
