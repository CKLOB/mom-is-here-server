package com.cklob.momishere.domain.calendar

import java.time.Instant
import java.time.LocalDate

interface CalendarService {
    fun getSetting(memberId: Long): CalendarSettingResDto

    /** 켜려면 CALENDAR_INTEGRATION 동의가 있어야 한다. 끄면 휴대폰에서 온 일정만 지우고 직접 적은 일정은 남긴다. */
    fun updateSetting(
        memberId: Long,
        reqDto: UpdateCalendarSettingReqDto,
    ): CalendarSettingResDto

    /**
     * externalId가 없으면 직접 적은 일정이라 연동 없이 만든다.
     * 있으면 휴대폰 일정이라 연동과 동의가 있을 때만 받고, 같은 회원의 기존 일정을 갱신한다. 장소는 저장하지 않는다.
     */
    fun addEvent(
        memberId: Long,
        reqDto: CreateCalendarEventReqDto,
    ): CalendarEventResDto

    /** 직접 적은 본인 일정만 수정한다. 출처를 모르는 예전 일정은 수정하면 직접 적은 일정이 된다. */
    fun updateEvent(
        memberId: Long,
        eventId: Long,
        reqDto: UpdateCalendarEventReqDto,
    ): CalendarEventResDto

    /** 본인 일정만 삭제한다. 없거나 다른 회원의 일정이면 404를 던진다. */
    fun deleteEvent(
        memberId: Long,
        eventId: Long,
    )

    /**
     * 본인 일정을 [completedAt]에 완료하거나, null이면 완료를 취소한다. 이미 완료했으면 처음 시각을 지킨다.
     * 휴대폰 일정도 된다. 다만 연동이나 동의가 없으면 목록에 없는 일정이라 404를 던진다.
     */
    fun changeCompletion(
        memberId: Long,
        eventId: Long,
        completedAt: Instant?,
    ): CalendarEventResDto

    /** 본인 일정 하나. 없거나 다른 회원의 일정이면 null이다. 연동과 동의는 보지 않는다. */
    fun findEvent(
        memberId: Long,
        eventId: Long,
    ): CalendarEventResDto?

    /** 연동을 켰고 동의도 했는지. AI가 일정을 쓸 수 있는지는 [canUseForAi]로 본다. */
    fun isIntegrated(memberId: Long): Boolean

    /**
     * [source]의 일정을 AI(채팅·통화·말로 바꾸기·브리핑·깨워줄지 묻는 제안)에 쓸 수 있는지.
     * 연동과 동의가 모두 있으면 모두 쓴다. 없으면 [AiManualEventsProperties]를 켰을 때 직접 적은 일정만 쓴다.
     */
    fun canUseForAi(
        memberId: Long,
        source: CalendarEventSource,
    ): Boolean

    /** 오늘 걸친 일정을 돌려준다. 휴대폰 일정은 연동·동의가 모두 있을 때만 넣는다. 날씨는 지역 설정만 있으면 항상 돌려준다. */
    fun getToday(memberId: Long): TodayResDto

    /** 날씨 제공자를 부르지 않고 오늘 일정 중 [canUseForAi]인 것만 돌려준다. 쓸 수 있는 출처가 없으면 null이다. */
    fun getTodayEvents(memberId: Long): List<CalendarEventResDto>?

    /** 두 시각 사이에 시작하는 일정의 시작 시각만 돌려준다. 제목은 읽지 않는다. 연동이나 동의가 없으면 null이다. */
    fun findEventStartTimes(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ): List<Instant>?

    /**
     * 회원 본인에게 보여 줄 일정 중 [from]부터 [toExclusive] 전까지 걸친 것. 먼저 시작해 이어지는 일정도 들어간다.
     * 직접 적은 일정은 늘 넣고 휴대폰 일정은 연동과 동의가 있을 때만 넣는다. AI에는 쓰지 않는다.
     */
    fun findVisibleEvents(
        memberId: Long,
        from: LocalDate,
        toExclusive: LocalDate,
    ): List<CalendarEventResDto>

    /** 해당 월에 걸친 일정과 루틴 기반 집안일 예정일을 날짜별로 돌려준다. 조회 범위는 현재 월 기준 전후 12개월이다. */
    fun getMonth(
        memberId: Long,
        reqDto: CalendarMonthReqDto,
    ): CalendarMonthResDto

    /** 날씨 설정(regionCode)에 사용할 수 있는 지원 지역 목록을 돌려준다. */
    fun listWeatherRegions(): List<WeatherRegionResDto>

    /** 오늘에 걸친 일정부터 오늘을 포함해 [days]일 안에 시작하는 일정까지 이른 순으로 최대 50개, [canUseForAi]인 것만 돌려준다. */
    fun getUpcomingEvents(
        memberId: Long,
        days: Long,
    ): UpcomingEventsResDto

    /** 두 시각 사이에 시작하는 일정을 이른 순으로 [canUseForAi]인 것만 돌려준다. 쓸 수 있는 출처가 없으면 조회하지 않고 null이다. */
    fun findEvents(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ): List<CalendarEventResDto>?

    /** 설정한 지역의 날씨. 지역이 없거나 제공자가 실패하면 null이다. 요약은 한국어다. */
    fun getWeather(memberId: Long): WeatherForecast?
}
