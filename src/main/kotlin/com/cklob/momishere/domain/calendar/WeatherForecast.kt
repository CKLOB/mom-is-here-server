package com.cklob.momishere.domain.calendar

import io.swagger.v3.oas.annotations.media.Schema

data class WeatherForecast(
    val regionCode: String,
    val summary: String,
    val temperatureCelsius: Double,
    @Schema(description = "강수확률입니다. 단위는 퍼센트이며 알 수 없으면 null입니다.")
    val precipitationProbability: Int? = null,
    @Schema(description = "오늘 최고기온입니다. 기상청 발표 시각에 따라 아직 없으면 null입니다.")
    val todayMaxCelsius: Double? = null,
    @Schema(description = "오늘 최저기온입니다. 기상청 발표 시각에 따라 아직 없으면 null입니다.")
    val todayMinCelsius: Double? = null,
)
