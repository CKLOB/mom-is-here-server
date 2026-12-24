package com.cklob.momishere.domain.schedule

/** 캘린더 일정과 루틴을 '일정' 하나로 다룬다. 저장과 규칙은 두 도메인의 서비스를 그대로 쓴다 (docs/spec/schedule.md). */
interface ScheduleService {
    /** 기간의 일정과 반복 예정일을 날짜순으로 돌려준다. 기간은 62일, 이번 달 앞뒤 12개월까지다. */
    fun listSchedules(
        memberId: Long,
        reqDto: ScheduleListReqDto,
    ): ScheduleListResDto

    /** 반복이 없으면 캘린더 일정으로, 있으면 루틴으로 저장한다. */
    fun createSchedule(
        memberId: Long,
        reqDto: SaveScheduleReqDto,
    ): ScheduleResDto

    /** 반복 여부는 바꿀 수 없다. 없거나 다른 회원의 것이면 404를 던진다. */
    fun updateSchedule(
        memberId: Long,
        kind: ScheduleKind,
        id: Long,
        reqDto: SaveScheduleReqDto,
    ): ScheduleResDto

    /** 일정을 지금 완료한다. 이미 완료했으면 그대로 돌려준다. REPEAT은 루틴 API로 완료하므로 400을 던진다. */
    fun completeSchedule(
        memberId: Long,
        kind: ScheduleKind,
        id: Long,
    ): ScheduleResDto

    /** 일정의 완료를 취소한다. 완료하지 않았으면 그대로 돌려준다. */
    fun cancelCompletion(
        memberId: Long,
        kind: ScheduleKind,
        id: Long,
    ): ScheduleResDto

    /** 없거나 다른 회원의 것이면 404를 던진다. */
    fun deleteSchedule(
        memberId: Long,
        kind: ScheduleKind,
        id: Long,
    )
}
