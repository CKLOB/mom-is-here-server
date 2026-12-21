package com.cklob.momishere.domain.checkincall

enum class CheckInCallFrequency(
    val intervalDays: Long,
) {
    DAILY(1),
    EVERY_OTHER_DAY(2),
    WEEKLY(7),
}

enum class CheckInCallStatus {
    REQUESTED,
    ACCEPTED,
    DECLINED,
    MISSED,
}
