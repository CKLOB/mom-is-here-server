package com.cklob.momishere.domain.calendar

/** 실제 제공자(OpenWeatherMap 등)를 감춘다. 교체는 이 인터페이스의 새 구현을 빈으로 등록하는 것으로 끝난다 (docs/adr/0004). */
interface WeatherProvider {
    fun getForecast(regionCode: String): WeatherForecast?
}
