package com.cklob.momishere.domain.calendar

interface CalendarService {
    fun getSetting(memberId: Long): CalendarSettingResDto

    /** 켜려면 CALENDAR_INTEGRATION 동의가 있어야 한다. 끄면 그동안 전달받은 일정을 지운다. */
    fun updateSetting(
        memberId: Long,
        reqDto: UpdateCalendarSettingReqDto,
    ): CalendarSettingResDto

    /** 연동이 꺼져 있거나 동의가 없으면 받지 않는다. */
    fun addEvent(
        memberId: Long,
        reqDto: CreateCalendarEventReqDto,
    ): CalendarEventResDto

    /** 연동·동의가 모두 있으면 오늘 일정을, 아니면 빈 목록을 돌려준다. 날씨는 지역 설정만 있으면 항상 돌려준다. */
    fun getToday(memberId: Long): TodayResDto
}
