package com.cklob.momishere.domain.calendar

import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KmaWeatherSupportTest {
    @Test
    fun `시도 코드와 법정동 코드와 시도명 모두 대표 격자로 매핑한다`() {
        val seoul = KmaGrid("11", nx = 60, ny = 127)
        assertEquals(seoul, KmaRegionGrid.resolve("11"))
        assertEquals(seoul, KmaRegionGrid.resolve("11680"))
        assertEquals(seoul, KmaRegionGrid.resolve("1168010100"))
        assertEquals(seoul, KmaRegionGrid.resolve("KR-11"))
        assertEquals(seoul, KmaRegionGrid.resolve("kr_11"))
        assertEquals(seoul, KmaRegionGrid.resolve("seoul"))
        assertEquals(seoul, KmaRegionGrid.resolve("서울"))
        assertEquals(seoul, KmaRegionGrid.resolve("서울특별시"))
    }

    @Test
    fun `강원과 전북은 구 코드와 신 코드가 같은 캐시 정규화 코드로 매핑된다`() {
        assertEquals(KmaRegionGrid.resolve("42"), KmaRegionGrid.resolve("51"))
        assertEquals("51", KmaRegionGrid.resolve("42")?.canonicalCode)

        assertEquals(KmaRegionGrid.resolve("45"), KmaRegionGrid.resolve("52"))
        assertEquals("52", KmaRegionGrid.resolve("45")?.canonicalCode)
    }

    @Test
    fun `알 수 없거나 빈 지역 코드는 null이다`() {
        assertNull(KmaRegionGrid.resolve(""))
        assertNull(KmaRegionGrid.resolve("   "))
        assertNull(KmaRegionGrid.resolve("99"))
        assertNull(KmaRegionGrid.resolve("UNKNOWN_CITY"))
    }

    @Test
    fun `기상청 발표 시각 10분 전이면 직전 발표 시각을 고른다`() {
        assertEquals(
            KmaBaseDateTime(baseDate = "20261217", baseTime = "2300"),
            resolveKmaBaseDateTime(ZonedDateTime.parse("2026-12-18T02:09:00+09:00")),
        )
        assertEquals(
            KmaBaseDateTime(baseDate = "20261218", baseTime = "0200"),
            resolveKmaBaseDateTime(ZonedDateTime.parse("2026-12-18T02:10:00+09:00")),
        )
        assertEquals(
            KmaBaseDateTime(baseDate = "20261217", baseTime = "2300"),
            resolveKmaBaseDateTime(ZonedDateTime.parse("2026-12-18T00:05:00+09:00")),
        )
        assertEquals(
            KmaBaseDateTime(baseDate = "20261218", baseTime = "0200"),
            resolveKmaBaseDateTime(ZonedDateTime.parse("2026-12-18T05:05:00+09:00")),
        )
        assertEquals(
            KmaBaseDateTime(baseDate = "20261218", baseTime = "0800"),
            resolveKmaBaseDateTime(ZonedDateTime.parse("2026-12-18T08:15:00+09:00")),
        )
        assertEquals(
            KmaBaseDateTime(baseDate = "20261218", baseTime = "2300"),
            resolveKmaBaseDateTime(ZonedDateTime.parse("2026-12-18T23:10:00+09:00")),
        )
    }

    @Test
    fun `강수형태가 있으면 하늘상태보다 우선하고 없으면 하늘상태를 요약으로 쓴다`() {
        assertEquals("비", toWeatherSummary(pty = "1", sky = "4"))
        assertEquals("비/눈", toWeatherSummary(pty = "2", sky = "4"))
        assertEquals("눈", toWeatherSummary(pty = "3", sky = "4"))
        assertEquals("소나기", toWeatherSummary(pty = "4", sky = "3"))
        assertEquals("맑음", toWeatherSummary(pty = "0", sky = "1"))
        assertEquals("구름 많음", toWeatherSummary(pty = "0", sky = "3"))
        assertEquals("흐림", toWeatherSummary(pty = "0", sky = "4"))
        assertNull(toWeatherSummary(pty = "0", sky = "9"))
    }

    @Test
    fun `예보 항목 중 현재 시각에 가장 가까운 슬롯을 고른다`() {
        val now = ZonedDateTime.parse("2026-12-18T08:40:00+09:00")
        val items =
            listOf(
                KmaForecastItem("TMP", "20261218", "0800", "3.0"),
                KmaForecastItem("SKY", "20261218", "0800", "1"),
                KmaForecastItem("PTY", "20261218", "0800", "0"),
                KmaForecastItem("TMP", "20261218", "0900", "5.5"),
                KmaForecastItem("SKY", "20261218", "0900", "4"),
                KmaForecastItem("PTY", "20261218", "0900", "1"),
            )

        val parsed = parseKmaForecast(items, now)

        assertEquals(ParsedWeather(summary = "비", temperatureCelsius = 5.5), parsed)
    }
}
