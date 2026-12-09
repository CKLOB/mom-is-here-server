package com.cklob.momishere.domain.notification

import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationSupportTest {
    @Test
    fun `조용한 시간이 설정되지 않았으면 항상 조용한 시간이 아니다`() {
        assertFalse(isWithinQuietHours(LocalTime.of(3, 0), null, null))
    }

    @Test
    fun `같은 날 구간이면 그 사이만 조용한 시간이다`() {
        val start = LocalTime.of(13, 0)
        val end = LocalTime.of(14, 0)

        assertTrue(isWithinQuietHours(LocalTime.of(13, 30), start, end))
        assertFalse(isWithinQuietHours(LocalTime.of(12, 59), start, end))
        assertFalse(isWithinQuietHours(LocalTime.of(14, 0), start, end))
    }

    @Test
    fun `자정을 넘기는 구간이면 시작 이후나 끝 이전이 조용한 시간이다`() {
        val start = LocalTime.of(22, 0)
        val end = LocalTime.of(7, 0)

        assertTrue(isWithinQuietHours(LocalTime.of(23, 0), start, end))
        assertTrue(isWithinQuietHours(LocalTime.of(6, 0), start, end))
        assertFalse(isWithinQuietHours(LocalTime.of(12, 0), start, end))
    }

    @Test
    fun `강도가 높을수록 하루 한도가 늘어난다`() {
        assertEquals(1, dailyLimitFor(NotificationIntensity.LOW))
        assertEquals(2, dailyLimitFor(NotificationIntensity.MEDIUM))
        assertEquals(4, dailyLimitFor(NotificationIntensity.HIGH))
    }

    @Test
    fun `강도에 따라 문구의 어조가 달라진다`() {
        val low = buildNaggingMessage("빨래", NotificationIntensity.LOW)
        val high = buildNaggingMessage("빨래", NotificationIntensity.HIGH)

        assertTrue(low.contains("빨래"))
        assertTrue(high.contains("빨래"))
        assertTrue(low != high)
    }
}
