package com.cklob.momishere.domain.calendar

import java.time.Instant

interface CalendarService {
    fun getSetting(memberId: Long): CalendarSettingResDto

    /** 켜려면 CALENDAR_INTEGRATION 동의가 있어야 한다. 끄면 그동안 전달받은 일정을 지운다. */
    fun updateSetting(
        memberId: Long,
        reqDto: UpdateCalendarSettingReqDto,
    ): CalendarSettingResDto

    /** 연동이 꺼져 있거나 동의가 없으면 받지 않는다. externalId가 있으면 같은 회원의 기존 일정을 갱신한다. */
    fun addEvent(
        memberId: Long,
        reqDto: CreateCalendarEventReqDto,
    ): CalendarEventResDto

    /** 본인 일정만 삭제한다. 없거나 다른 회원의 일정이면 404를 던진다. */
    fun deleteEvent(
        memberId: Long,
        eventId: Long,
    )

    /** 연동·동의가 모두 있으면 오늘 일정을, 아니면 빈 목록을 돌려준다. 날씨는 지역 설정만 있으면 항상 돌려준다. */
    fun getToday(memberId: Long): TodayResDto

    /** 날씨 제공자를 부르지 않고 오늘 일정만 돌려준다. 연동이나 동의가 없으면 빈 목록이다. */
    fun getTodayEvents(memberId: Long): List<CalendarEventResDto>

    /** 두 시각 사이에 시작하는 일정의 시작 시각만 돌려준다. 제목은 읽지 않는다. 연동이나 동의가 없으면 null이다. */
    fun findEventStartTimes(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ): List<Instant>?

    /** 해당 월의 연동 일정과 루틴 기반 집안일 예정일을 날짜별로 돌려준다. 조회 범위는 현재 월 기준 전후 12개월이다. */
    fun getMonth(
        memberId: Long,
        reqDto: CalendarMonthReqDto,
    ): CalendarMonthResDto

    /** 날씨 설정(regionCode)에 사용할 수 있는 지원 지역 목록을 돌려준다. */
    fun listWeatherRegions(): List<WeatherRegionResDto>

    /** 오늘에 걸친 일정부터 오늘을 포함해 [days]일 안에 시작하는 일정까지 이른 순으로 최대 50개 돌려준다. 연동이나 동의가 없으면 빈 목록이다. */
    fun getUpcomingEvents(
        memberId: Long,
        days: Long,
    ): UpcomingEventsResDto

    /** 두 시각 사이에 시작하는 일정을 이른 순으로 모두 돌려준다. 연동이나 동의가 없으면 조회하지 않고 null이다. */
    fun findEvents(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ): List<CalendarEventResDto>?

    /** 설정한 지역의 날씨. 지역이 없거나 제공자가 실패하면 null이다. 요약은 한국어다. */
    fun getWeather(memberId: Long): WeatherForecast?
}
