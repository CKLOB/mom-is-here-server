package com.cklob.momishere.domain.checkincall

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CheckInCallSupportTest {
    private val zoneId = ZoneId.of("Asia/Seoul")

    @Test
    fun `선호 시간대 시작이 종료보다 늦거나 같으면 400이다`() {
        val equal =
            UpdateCheckInCallSettingReqDto(
                enabled = true,
                frequency = CheckInCallFrequency.DAILY,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(10, 0),
            )
        val reversed = equal.copy(preferredWindowStart = LocalTime.of(20, 0), preferredWindowEnd = LocalTime.of(10, 0))

        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { validateCheckInCallSetting(equal) }.status)
        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { validateCheckInCallSetting(reversed) }.status)
    }

    @Test
    fun `방해 금지 시간은 시작과 끝을 모두 입력해야 하며 서로 달라야 한다`() {
        val onlyStart =
            UpdateCheckInCallSettingReqDto(
                enabled = true,
                frequency = CheckInCallFrequency.DAILY,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(20, 0),
                quietHoursStart = LocalTime.of(22, 0),
                quietHoursEnd = null,
            )
        val sameQuiet = onlyStart.copy(quietHoursEnd = LocalTime.of(22, 0))
        val overnightQuiet = onlyStart.copy(quietHoursStart = LocalTime.of(22, 0), quietHoursEnd = LocalTime.of(7, 0))

        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { validateCheckInCallSetting(onlyStart) }.status)
        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { validateCheckInCallSetting(sameQuiet) }.status)
        validateCheckInCallSetting(overnightQuiet)
    }

    @Test
    fun `회원과 날짜별 무작위 예정 시각은 선호 시간대 안에 결정적으로 생성된다`() {
        val date = LocalDate.of(2026, 12, 21)
        val start = LocalTime.of(10, 0)
        val end = LocalTime.of(20, 0)

        val first = scheduledTimeFor(1L, date, start, end)
        val second = scheduledTimeFor(1L, date, start, end)

        assertEquals(first, second)
        assertTrue(!first.isBefore(start) && first.isBefore(end))
    }

    @Test
    fun `주기별 최소 간격을 만족할 때만 발신 대상이 된다`() {
        val today = LocalDate.of(2026, 12, 21)

        assertTrue(isFrequencySatisfied(CheckInCallFrequency.DAILY, today.minusDays(1), today))
        assertFalse(isFrequencySatisfied(CheckInCallFrequency.DAILY, today, today))

        assertFalse(isFrequencySatisfied(CheckInCallFrequency.EVERY_OTHER_DAY, today.minusDays(1), today))
        assertTrue(isFrequencySatisfied(CheckInCallFrequency.EVERY_OTHER_DAY, today.minusDays(2), today))

        assertFalse(isFrequencySatisfied(CheckInCallFrequency.WEEKLY, today.minusDays(6), today))
        assertTrue(isFrequencySatisfied(CheckInCallFrequency.WEEKLY, today.minusDays(7), today))
        assertTrue(isFrequencySatisfied(CheckInCallFrequency.WEEKLY, null, today))
    }

    @Test
    fun `방해 금지, 스누즈, 하루 1회 제한을 존중해 발신 대상을 선정한다`() {
        val date = LocalDate.of(2026, 12, 21)
        val setting =
            CheckInCallSetting(
                memberId = 1L,
                enabled = true,
                frequency = CheckInCallFrequency.DAILY,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(20, 0),
                quietHoursStart = LocalTime.of(12, 0),
                quietHoursEnd = LocalTime.of(13, 0),
            )
        val target = scheduledTimeFor(1L, date, setting.preferredWindowStart, setting.preferredWindowEnd)
        val atTarget = LocalDateTime.of(date, target).atZone(zoneId).toInstant()
        val beforeTarget =
            if (target.isAfter(setting.preferredWindowStart)) {
                LocalDateTime.of(date, target.minusMinutes(1)).atZone(zoneId).toInstant()
            } else {
                LocalDateTime.of(date, LocalTime.of(9, 59)).atZone(zoneId).toInstant()
            }

        assertFalse(isCheckInCallDue(setting, beforeTarget, zoneId, null, alreadyCalledToday = false))
        assertFalse(isCheckInCallDue(setting, atTarget, zoneId, null, alreadyCalledToday = true))

        val snoozed =
            CheckInCallSetting(
                memberId = 1L,
                enabled = true,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(20, 0),
                snoozeUntil = atTarget.plusSeconds(60),
            )
        assertFalse(isCheckInCallDue(snoozed, atTarget, zoneId, null, alreadyCalledToday = false))

        val inQuiet =
            CheckInCallSetting(
                memberId = 1L,
                enabled = true,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(20, 0),
                quietHoursStart = LocalTime.of(10, 0),
                quietHoursEnd = LocalTime.of(20, 0),
            )
        assertFalse(isCheckInCallDue(inQuiet, atTarget, zoneId, null, alreadyCalledToday = false))

        val eligible =
            CheckInCallSetting(
                memberId = 1L,
                enabled = true,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(20, 0),
            )
        assertTrue(isCheckInCallDue(eligible, atTarget, zoneId, date.minusDays(1), alreadyCalledToday = false))
        assertFalse(
            isCheckInCallDue(
                eligible,
                LocalDateTime.of(date, LocalTime.of(20, 0)).atZone(zoneId).toInstant(),
                zoneId,
                date.minusDays(1),
                alreadyCalledToday = false,
            ),
        )
    }

    @Test
    fun `기능이 꺼져 있으면 발신하지 않는다`() {
        val setting = CheckInCallSetting(memberId = 1L, enabled = false)

        assertFalse(isCheckInCallDue(setting, Instant.parse("2026-12-21T06:00:00Z"), zoneId, null, alreadyCalledToday = false))
    }
}
