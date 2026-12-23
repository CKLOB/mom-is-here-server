package com.cklob.momishere.domain.calendar

import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        assertNull(KmaRegionGrid.resolve("서울 없는구"))
        assertNull(KmaRegionGrid.resolve("없는시 마포구"))
    }

    @Test
    fun `LCC 위경도 변환이 기상청 공식 격자 좌표와 일치한다`() {
        assertEquals(60 to 127, kmaLatLonToGrid(37.5665, 126.9780)) // 서울시청
        assertEquals(98 to 76, kmaLatLonToGrid(35.1796, 129.0756)) // 부산시청
        assertEquals(52 to 38, kmaLatLonToGrid(33.4890, 126.4983)) // 제주도청
        assertEquals(58 to 127, kmaLatLonToGrid(37.566324, 126.901491)) // 마포구청
        assertEquals(61 to 126, kmaLatLonToGrid(37.517236, 127.047325)) // 강남구청
        assertEquals(62 to 124, kmaLatLonToGrid(37.420027, 127.126777)) // 성남시청
        assertEquals(99 to 75, kmaLatLonToGrid(35.163106, 129.163590)) // 해운대구청
    }

    @Test
    fun `시도 구군 형식과 시도 별칭 조합 모두 구군 격자로 매핑한다`() {
        val mapo = KmaGrid("11:58:127", nx = 58, ny = 127)
        assertEquals(mapo, KmaRegionGrid.resolve("서울 마포구"))
        assertEquals(mapo, KmaRegionGrid.resolve("서울특별시 마포구"))
        assertEquals(mapo, KmaRegionGrid.resolve("서울시 마포구"))
        assertEquals(mapo, KmaRegionGrid.resolve("  서울   마포구  "))
        assertEquals(mapo, KmaRegionGrid.resolve("SEOUL 마포구"))
        assertEquals(mapo, KmaRegionGrid.resolve("11 마포구"))
        assertEquals(mapo, KmaRegionGrid.resolve("서울 마포구 합정동"))

        val seongnam = KmaGrid("41:62:124", nx = 62, ny = 124)
        assertEquals(seongnam, KmaRegionGrid.resolve("경기 성남시"))
        assertEquals(seongnam, KmaRegionGrid.resolve("경기도 성남시"))
        assertEquals(seongnam, KmaRegionGrid.resolve("경기 성남시 분당구"))

        assertEquals(KmaGrid("26:99:75", nx = 99, ny = 75), KmaRegionGrid.resolve("부산 해운대구"))
        assertEquals(KmaGrid("27:89:90", nx = 89, ny = 90), KmaRegionGrid.resolve("대구 수성구"))
        assertEquals(KmaGrid("27:88:99", nx = 88, ny = 99), KmaRegionGrid.resolve("대구 군위군"))
        assertEquals(KmaGrid("28:55:123", nx = 55, ny = 123), KmaRegionGrid.resolve("인천 연수구"))
        assertEquals(KmaGrid("29:57:74", nx = 57, ny = 74), KmaRegionGrid.resolve("광주 광산구"))
        assertEquals(KmaGrid("30:67:101", nx = 67, ny = 101), KmaRegionGrid.resolve("대전 유성구"))
        assertEquals(KmaGrid("31:101:83", nx = 101, ny = 83), KmaRegionGrid.resolve("울산 울주군"))
        assertEquals(KmaGrid("51", nx = 73, ny = 134), KmaRegionGrid.resolve("강원 전체"))
    }

    @Test
    fun `지원 지역 목록은 서울 25구, 경기 31시군, 6대 광역시 구군과 나머지 시도를 모두 포함한다`() {
        val regions = KmaRegionGrid.supportedRegions()
        val bySido = regions.groupBy { it.sido }

        assertEquals(25, bySido["서울"]?.size)
        assertEquals(31, bySido["경기"]?.size)
        assertEquals(16, bySido["부산"]?.size)
        assertEquals(9, bySido["대구"]?.size)
        assertEquals(10, bySido["인천"]?.size)
        assertEquals(5, bySido["광주"]?.size)
        assertEquals(5, bySido["대전"]?.size)
        assertEquals(5, bySido["울산"]?.size)
        assertEquals(115, regions.size)

        // 모든 지역 코드는 중복 없고 50자 이내이며 resolve 결과가 자신의 격자와 일치해야 한다.
        assertEquals(regions.size, regions.map { it.code }.toSet().size)
        regions.forEach { region ->
            assertTrue(region.code.length <= 50, "code too long: ${region.code}")
            assertTrue(region.grid.nx in 1..149, "nx out of bounds: $region")
            assertTrue(region.grid.ny in 1..253, "ny out of bounds: $region")
            assertEquals(region.grid, KmaRegionGrid.resolve(region.code), "resolve mismatch: ${region.code}")
        }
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

    @Test
    fun `가장 가까운 슬롯의 강수확률을 함께 뽑는다`() {
        val now = ZonedDateTime.parse("2026-12-18T08:40:00+09:00")
        val items =
            listOf(
                KmaForecastItem("TMP", "20261218", "0900", "5.5"),
                KmaForecastItem("SKY", "20261218", "0900", "4"),
                KmaForecastItem("PTY", "20261218", "0900", "0"),
                KmaForecastItem("POP", "20261218", "0900", "60"),
            )

        val parsed = parseKmaForecast(items, now)

        assertEquals(60, parsed?.precipitationProbability)
    }

    @Test
    fun `오늘의 TMX와 TMN이 있으면 하루 한 번만 나와도 최고·최저 기온으로 뽑는다`() {
        val now = ZonedDateTime.parse("2026-12-18T08:40:00+09:00")
        val items =
            listOf(
                KmaForecastItem("TMP", "20261218", "0900", "5.5"),
                KmaForecastItem("SKY", "20261218", "0900", "4"),
                KmaForecastItem("PTY", "20261218", "0900", "0"),
                KmaForecastItem("TMX", "20261218", "1500", "8.0"),
                KmaForecastItem("TMN", "20261218", "0600", "-2.0"),
            )

        val parsed = parseKmaForecast(items, now)

        assertEquals(8.0, parsed?.todayMaxCelsius)
        assertEquals(-2.0, parsed?.todayMinCelsius)
    }

    @Test
    fun `오늘 TMX나 TMN이 아직 발표되지 않았으면 오류 없이 null이다`() {
        val now = ZonedDateTime.parse("2026-12-18T02:40:00+09:00")
        val items =
            listOf(
                KmaForecastItem("TMP", "20261218", "0200", "1.0"),
                KmaForecastItem("SKY", "20261218", "0200", "1"),
                KmaForecastItem("PTY", "20261218", "0200", "0"),
                // 이른 새벽 발표라 오늘 최저기온(TMN)만 있고 최고기온(TMX)은 아직 없다.
                KmaForecastItem("TMN", "20261218", "0600", "-2.0"),
            )

        val parsed = parseKmaForecast(items, now)

        assertEquals(-2.0, parsed?.todayMinCelsius)
        assertNull(parsed?.todayMaxCelsius)
    }

    @Test
    fun `parseTodayMinMax는 내일 TMX와 TMN을 오늘 것으로 섞지 않는다`() {
        val items =
            listOf(
                KmaForecastItem("TMX", "20261218", "1500", "8.0"),
                KmaForecastItem("TMN", "20261218", "0600", "-2.0"),
                KmaForecastItem("TMX", "20261219", "1500", "9.0"),
                KmaForecastItem("TMN", "20261219", "0600", "-1.0"),
            )

        val (max, min) = parseTodayMinMax(items, LocalDate.parse("2026-12-18"))

        assertEquals(8.0 to -2.0, max to min)
    }
}
