package com.cklob.momishere.domain.calendar

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalendarSupportTest {
    @Test
    fun `연동을 켰고 동의도 있으면 연동된 상태다`() {
        assertTrue(isCalendarIntegrated(syncEnabled = true, consentAgreed = true))
    }

    @Test
    fun `연동을 껐으면 동의가 있어도 연동된 상태가 아니다`() {
        assertFalse(isCalendarIntegrated(syncEnabled = false, consentAgreed = true))
    }

    @Test
    fun `동의가 없으면 연동을 켰어도 연동된 상태가 아니다`() {
        assertFalse(isCalendarIntegrated(syncEnabled = true, consentAgreed = false))
    }

    @Test
    fun `연동을 끄고 동의도 없으면 당연히 연동된 상태가 아니다`() {
        assertFalse(isCalendarIntegrated(syncEnabled = false, consentAgreed = false))
    }
}
