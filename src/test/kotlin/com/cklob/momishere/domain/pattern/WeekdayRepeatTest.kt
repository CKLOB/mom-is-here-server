package com.cklob.momishere.domain.pattern

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class WeekdayRepeatTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val tuesdayAndFriday = setOf(DayOfWeek.FRIDAY, DayOfWeek.TUESDAY)

    @Test
    fun `기준 날짜가 반복 요일이면 그날이 예정일이다`() {
        val tuesday = LocalDate.of(2026, 12, 22)

        assertEquals(tuesday.atTime(18, 0).atZone(zone).toInstant(), nextWeekdayDueAt(tuesdayAndFriday, tuesday, zone))
    }

    @Test
    fun `반복 요일이 아니면 다음 반복 요일로 넘어가고 주가 바뀌어도 이어진다`() {
        assertEquals(LocalDate.of(2026, 12, 25), dueDate(LocalDate.of(2026, 12, 23)))
        assertEquals(LocalDate.of(2026, 12, 29), dueDate(LocalDate.of(2026, 12, 26)))
    }

    @Test
    fun `맞는 요일이 하나도 없으면 끝없이 찾지 않고 오류로 끝난다`() {
        val from = LocalDate.of(2026, 12, 23)

        @Suppress("UNCHECKED_CAST")
        val onlyNull = setOf<DayOfWeek?>(null) as Set<DayOfWeek>

        assertFailsWith<NoSuchElementException> { nextWeekdayDueAt(emptySet(), from, zone) }
        assertFailsWith<NoSuchElementException> { nextWeekdayDueAt(onlyNull, from, zone) }
    }

    @Test
    fun `요일은 월요일부터 순서대로 저장하고 그대로 읽는다`() {
        val converter = WeekdaysConverter()

        assertEquals("TUESDAY,FRIDAY", converter.convertToDatabaseColumn(tuesdayAndFriday))
        assertEquals(tuesdayAndFriday, converter.convertToEntityAttribute("TUESDAY,FRIDAY"))
        assertNull(converter.convertToDatabaseColumn(null))
        assertNull(converter.convertToEntityAttribute(null))
    }

    private fun dueDate(from: LocalDate) = nextWeekdayDueAt(tuesdayAndFriday, from, zone).atZone(zone).toLocalDate()
}
