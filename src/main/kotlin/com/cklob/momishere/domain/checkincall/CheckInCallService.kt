package com.cklob.momishere.domain.checkincall

import java.time.Clock
import java.time.Instant

interface CheckInCallService {
    fun getSetting(memberId: Long): CheckInCallSettingResDto

    fun updateSetting(
        memberId: Long,
        reqDto: UpdateCheckInCallSettingReqDto,
    ): CheckInCallSettingResDto

    /** 본인의 응답 대기(REQUESTED) 안부 전화 요청을 거절한다. */
    fun decline(
        memberId: Long,
        checkInCallId: Long,
    ): CheckInCallResDto

    /** 본인의 응답 대기(REQUESTED) 안부 전화 요청을 수락하고 생성된 AI 통화 ID를 연결한다. */
    fun accept(
        memberId: Long,
        checkInCallId: Long,
        aiCallId: Long,
    ): CheckInCallResDto

    /** 예정 시각이 도래한 활성 회원에게 안부 전화 푸시를 발송하고, 발송 건수를 반환한다. */
    fun dispatchDueCheckInCalls(clock: Clock = Clock.systemDefaultZone()): Int

    /** 응답 대기 시간이 지난 요청을 MISSED로 전환하고, 전환 건수를 반환한다. */
    fun markMissedCheckInCalls(now: Instant = Instant.now()): Int
}
