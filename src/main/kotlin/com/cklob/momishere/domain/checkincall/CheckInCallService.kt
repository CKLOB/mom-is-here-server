package com.cklob.momishere.domain.checkincall

import com.cklob.momishere.domain.ai.clone.CloneResDto
import com.cklob.momishere.domain.ai.clone.ParentLabel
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

    /** 본인의 응답 대기(REQUESTED) 또는 방금 놓친(MISSED) 안부 전화 요청을 수락하고 생성된 AI 통화 ID를 연결한다. */
    fun accept(
        memberId: Long,
        checkInCallId: Long,
        aiCallId: Long,
    ): CheckInCallResDto

    /** 예정 시각이 도래한 활성 회원에게 안부 전화 푸시를 발송하고, 발송 건수를 반환한다. */
    fun dispatchDueCheckInCalls(clock: Clock = Clock.systemDefaultZone()): Int

    /** 허용 목록에 있는 회원 본인에게 설정과 오늘 기록에 상관없이 지금 바로 건다. 오늘 기록은 새 기록으로 바꾼다. */
    fun dispatchTestCheckInCall(
        memberId: Long,
        clock: Clock = Clock.systemDefaultZone(),
    ): CheckInCallResDto

    /** 응답 대기 시간이 지난 요청을 MISSED로 전환하고, 전환 건수를 반환한다. */
    fun markMissedCheckInCalls(now: Instant = Instant.now()): Int

    /** 안부 전화를 건 사람. 전화가 울릴 때 보인 호칭과 받은 뒤 말하는 AI를 맞춘다. */
    fun findCaller(memberId: Long): CheckInCaller
}

/** clone은 부모가 켜 둔 활성 클론일 때만 있다. */
data class CheckInCaller(
    val parentLabel: ParentLabel,
    val clone: CloneResDto?,
)
