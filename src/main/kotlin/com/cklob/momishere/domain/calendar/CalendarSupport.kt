package com.cklob.momishere.domain.calendar

/** 연동을 켰고 동의도 있어야 실제로 캘린더 데이터를 쓴다. 둘 중 하나라도 아니면 수동 설정으로 대체한다. */
fun isCalendarIntegrated(
    syncEnabled: Boolean,
    consentAgreed: Boolean,
): Boolean = syncEnabled && consentAgreed
