package com.cklob.momishere.domain.pattern

import jakarta.persistence.AttributeConverter
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 시각을 정하지 않은 요일 반복과 한 번만 할 일의 예정 시각. 이 시각 전까지는 브리핑이 놓친 일로 보지 않고, 잔소리는 당일 저녁에 나간다. */
val DAY_DUE_TIME: LocalTime = LocalTime.of(18, 0)

private const val DAYS_IN_WEEK = 7L

/** [from]을 포함해 가장 가까운 반복 요일의 [time]. 요일은 7일 안에 반드시 돌아오므로 그 안에 없으면 오류로 끝낸다. */
fun nextWeekdayDueAt(
    weekdays: Set<DayOfWeek>,
    from: LocalDate,
    zone: ZoneId,
    time: LocalTime = DAY_DUE_TIME,
): Instant =
    (0L until DAYS_IN_WEEK)
        .map(from::plusDays)
        .first { it.dayOfWeek in weekdays }
        .atTime(time)
        .atZone(zone)
        .toInstant()

/** 반복 요일을 "TUESDAY,FRIDAY"처럼 한 컬럼에 저장한다. */
class WeekdaysConverter : AttributeConverter<Set<DayOfWeek>, String> {
    override fun convertToDatabaseColumn(attribute: Set<DayOfWeek>?): String? = attribute?.sorted()?.joinToString(",")

    override fun convertToEntityAttribute(dbData: String?): Set<DayOfWeek>? = dbData?.split(",")?.map(DayOfWeek::valueOf)?.toSet()
}
