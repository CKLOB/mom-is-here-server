package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.auth.MemberLanguage
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.math.abs

internal val KMA_ZONE: ZoneId = ZoneId.of("Asia/Seoul")

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
private val DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmm")
private val CACHE_BUCKET_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHH")

// 기상청 단기예보(getVilageFcst) 발표 시각(KST). 각 시각 + 10분 이후부터 API로 제공된다.
private val BASE_HOURS = listOf(2, 5, 8, 11, 14, 17, 20, 23)
private const val PUBLISH_DELAY_MINUTES = 10L

data class KmaBaseDateTime(
    val baseDate: String,
    val baseTime: String,
)

data class KmaForecastItem(
    val category: String?,
    val fcstDate: String?,
    val fcstTime: String?,
    val fcstValue: String?,
)

data class ParsedWeather(
    val summary: String,
    val temperatureCelsius: Double,
    // 셋 다 구버전 캐시(Redis)에는 없던 필드다. 기존 캐시 JSON을 역직렬화해도 실패하지 않도록 반드시 null 기본값을 둔다.
    val precipitationProbability: Int? = null,
    val todayMaxCelsius: Double? = null,
    val todayMinCelsius: Double? = null,
)

private data class SlotMatch(
    val distanceMinutes: Long,
    val slotTime: LocalDateTime,
    val summary: String,
    val temperatureCelsius: Double,
    val precipitationProbability: Int?,
)

/** 현재 KST 시각 기준으로 조회 가능한 가장 최근 기상청 단기예보 발표 시각(base_date, base_time)을 계산한다. */
internal fun resolveKmaBaseDateTime(nowKst: ZonedDateTime): KmaBaseDateTime {
    val kst = nowKst.withZoneSameInstant(KMA_ZONE)
    val adjusted = kst.minusMinutes(PUBLISH_DELAY_MINUTES)
    val baseHour = BASE_HOURS.lastOrNull { it <= adjusted.hour }
    return if (baseHour != null) {
        KmaBaseDateTime(
            baseDate = adjusted.toLocalDate().format(DATE_FORMAT),
            baseTime = "%02d00".format(baseHour),
        )
    } else {
        val previousDay: LocalDate = adjusted.toLocalDate().minusDays(1)
        KmaBaseDateTime(
            baseDate = previousDay.format(DATE_FORMAT),
            baseTime = "2300",
        )
    }
}

/** 지역·시간 단위 캐시 키에 쓸 KST 시각 버킷(`yyyyMMddHH`). */
internal fun kmaCacheBucket(nowKst: ZonedDateTime): String = nowKst.withZoneSameInstant(KMA_ZONE).format(CACHE_BUCKET_FORMAT)

/** 기상청 단기예보 항목 목록에서 현재 시각에 가장 가까운 슬롯의 요약·기온·강수확률을 뽑고, 오늘 최고·최저 기온을 더한다. */
internal fun parseKmaForecast(
    items: List<KmaForecastItem>,
    nowKst: ZonedDateTime,
): ParsedWeather? {
    val target = nowKst.withZoneSameInstant(KMA_ZONE).toLocalDateTime()

    val candidates =
        items
            .filter { !it.fcstDate.isNullOrBlank() && !it.fcstTime.isNullOrBlank() && !it.category.isNullOrBlank() }
            .groupBy { it.fcstDate!! to it.fcstTime!! }
            .mapNotNull { (slot, slotItems) ->
                val slotTime = parseSlotDateTime(slot.first, slot.second) ?: return@mapNotNull null
                val byCategory = slotItems.associate { it.category!! to it.fcstValue }
                val temp = byCategory["TMP"]?.toDoubleOrNull() ?: return@mapNotNull null
                val summary = toWeatherSummary(pty = byCategory["PTY"], sky = byCategory["SKY"]) ?: return@mapNotNull null
                val pop = byCategory["POP"]?.toIntOrNull()
                val distanceMinutes = abs(Duration.between(target, slotTime).toMinutes())
                SlotMatch(distanceMinutes, slotTime, summary, temp, pop)
            }

    val nearest =
        candidates.minWithOrNull(compareBy<SlotMatch> { it.distanceMinutes }.thenBy { it.slotTime }) ?: return null
    val (todayMax, todayMin) = parseTodayMinMax(items, target.toLocalDate())

    return ParsedWeather(
        summary = nearest.summary,
        temperatureCelsius = nearest.temperatureCelsius,
        precipitationProbability = nearest.precipitationProbability,
        todayMaxCelsius = todayMax,
        todayMinCelsius = todayMin,
    )
}

/**
 * 오늘 날짜의 TMX(최고기온)·TMN(최저기온)을 전체 항목에서 찾는다.
 * 기상청 발표 시각에 따라 둘 중 하나 또는 둘 다 아직 없을 수 있다. 그 경우 없는 쪽은 오류가 아니라 null이다.
 * 반환값은 (최고기온, 최저기온) 순서다.
 */
internal fun parseTodayMinMax(
    items: List<KmaForecastItem>,
    today: LocalDate,
): Pair<Double?, Double?> {
    val todayDate = today.format(DATE_FORMAT)
    val todayItems = items.filter { it.fcstDate == todayDate }
    val max = todayItems.firstOrNull { it.category == "TMX" }?.fcstValue?.toDoubleOrNull()
    val min = todayItems.firstOrNull { it.category == "TMN" }?.fcstValue?.toDoubleOrNull()
    return max to min
}

/**
 * 기상청 강수형태(PTY)·하늘상태(SKY) 코드를 한국어 요약으로 바꾼다.
 * 반환 문구는 `BriefingSupport.toAiWeather()`의 키워드(눈·비·소나기·흐림·구름·맑)와 일치한다.
 */
internal fun toWeatherSummary(
    pty: String?,
    sky: String?,
): String? {
    when (pty?.trim()) {
        "1" -> return "비"
        "2" -> return "비/눈"
        "3" -> return "눈"
        "4" -> return "소나기"
    }
    return when (sky?.trim()) {
        "1" -> "맑음"
        "3" -> "구름 많음"
        "4" -> "흐림"
        else -> null
    }
}

private val WEATHER_SUMMARY_EN =
    mapOf(
        "비" to "Rain",
        "비/눈" to "Rain/Snow",
        "눈" to "Snow",
        "소나기" to "Showers",
        "맑음" to "Clear",
        "구름 많음" to "Mostly Cloudy",
        "흐림" to "Cloudy",
    )

private val WEATHER_SUMMARY_JA =
    mapOf(
        "비" to "雨",
        "비/눈" to "雨/雪",
        "눈" to "雪",
        "소나기" to "にわか雨",
        "맑음" to "晴れ",
        "구름 많음" to "曇りがち",
        "흐림" to "曇り",
    )

/** 기상청 한국어 날씨 요약을 회원 언어에 맞게 바꾼다. 알 수 없는 문구는 그대로 둔다. */
fun localizeWeatherSummary(
    summary: String,
    language: MemberLanguage = MemberLanguage.KO,
): String =
    when (language) {
        MemberLanguage.KO -> summary
        MemberLanguage.EN -> WEATHER_SUMMARY_EN[summary] ?: summary
        MemberLanguage.JA -> WEATHER_SUMMARY_JA[summary] ?: summary
    }

private fun parseSlotDateTime(
    fcstDate: String,
    fcstTime: String,
): LocalDateTime? =
    try {
        LocalDateTime.parse(fcstDate + fcstTime, DATE_TIME_FORMAT)
    } catch (_: DateTimeParseException) {
        null
    }
