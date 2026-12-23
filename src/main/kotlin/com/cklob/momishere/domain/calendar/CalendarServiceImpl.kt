package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@Service
@Transactional(readOnly = true)
class CalendarServiceImpl(
    private val calendarSyncSettingRepository: CalendarSyncSettingRepository,
    private val calendarEventRepository: CalendarEventRepository,
    private val consentService: ConsentService,
    private val weatherProvider: WeatherProvider,
    private val routineService: RoutineService,
    private val memberService: MemberService,
    private val clock: Clock = Clock.systemDefaultZone(),
) : CalendarService {
    override fun getSetting(memberId: Long): CalendarSettingResDto = findSettingOrDefault(memberId).toResDto()

    @Transactional
    override fun updateSetting(
        memberId: Long,
        reqDto: UpdateCalendarSettingReqDto,
    ): CalendarSettingResDto {
        if (reqDto.enabled) {
            consentService.requireAgreed(memberId, ConsentType.CALENDAR_INTEGRATION)
        }
        val setting = findOrCreateSetting(memberId)
        setting.enabled = reqDto.enabled
        setting.regionCode = reqDto.regionCode
        setting.updatedAt = Instant.now()
        // 연동을 끄면 그동안 앱이 전달한 일정을 지우고 지역 기반 수동 설정만 남긴다.
        if (!reqDto.enabled) {
            calendarEventRepository.deleteAllByMemberId(memberId)
        }
        return calendarSyncSettingRepository.save(setting).toResDto()
    }

    @Transactional
    override fun addEvent(
        memberId: Long,
        reqDto: CreateCalendarEventReqDto,
    ): CalendarEventResDto {
        val setting = findSettingOrDefault(memberId)
        if (!setting.enabled) {
            throw ExpectedException("캘린더 연동이 꺼져 있습니다. 먼저 켜 주세요.", HttpStatus.FORBIDDEN)
        }
        consentService.requireAgreed(memberId, ConsentType.CALENDAR_INTEGRATION)
        val normalizedExternalId = reqDto.externalId?.trim()?.takeIf { it.isNotEmpty() }
        val existing = normalizedExternalId?.let { calendarEventRepository.findByMemberIdAndExternalId(memberId, it) }
        val event =
            if (existing != null) {
                existing.update(title = reqDto.title, startAt = reqDto.startAt, endAt = reqDto.endAt)
                calendarEventRepository.save(existing)
            } else {
                calendarEventRepository.save(
                    CalendarEvent(
                        memberId = memberId,
                        title = reqDto.title,
                        startAt = reqDto.startAt,
                        endAt = reqDto.endAt,
                        externalId = normalizedExternalId,
                    ),
                )
            }
        return event.toResDto()
    }

    @Transactional
    override fun deleteEvent(
        memberId: Long,
        eventId: Long,
    ) {
        val event =
            calendarEventRepository.findByIdAndMemberId(eventId, memberId)
                ?: throw ExpectedException("일정을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        calendarEventRepository.delete(event)
    }

    // 날씨 제공자를 기다리는 동안 DB 커넥션을 잡지 않는다. 조회는 각자 짧은 트랜잭션으로 끝난다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun getToday(memberId: Long): TodayResDto {
        val setting = findSettingOrDefault(memberId)
        val integrated = isCalendarIntegrated(setting.enabled, consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION))

        val events = if (integrated) findTodayEvents(memberId) else emptyList()

        val language = memberService.findLanguage(memberId)
        val weather =
            setting.regionCode?.let { weatherProvider.getForecast(it) }?.let { forecast ->
                forecast.copy(summary = localizeWeatherSummary(forecast.summary, language))
            }
        return TodayResDto(calendarIntegrated = integrated, events = events, weather = weather)
    }

    override fun getTodayEvents(memberId: Long): List<CalendarEventResDto> =
        if (isIntegrated(memberId)) findTodayEvents(memberId) else emptyList()

    override fun findEventStartTimes(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ): List<Instant>? = if (isIntegrated(memberId)) calendarEventRepository.findStartTimes(memberId, from, toExclusive) else null

    override fun getUpcomingEvents(
        memberId: Long,
        days: Long,
    ): UpcomingEventsResDto {
        val enabled = findSettingOrDefault(memberId).enabled
        if (!isCalendarIntegrated(enabled, consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION))) {
            return UpcomingEventsResDto(calendarIntegrated = false, events = emptyList())
        }
        val today = LocalDate.now(clock)
        val events =
            calendarEventRepository.findTop50ByMemberIdAndEndAtAfterAndStartAtBeforeOrderByStartAtAsc(
                memberId,
                today.atStartOfDay(clock.zone).toInstant(),
                today.plusDays(days).atStartOfDay(clock.zone).toInstant(),
            )
        return UpcomingEventsResDto(calendarIntegrated = true, events = events.map { it.toResDto() })
    }

    override fun findEvents(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ): List<CalendarEventResDto>? {
        if (!isIntegrated(memberId)) return null
        return calendarEventRepository
            .findAllByMemberIdAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(memberId, from, toExclusive)
            .map { it.toResDto() }
    }

    // 날씨 제공자를 기다리는 동안 DB 커넥션을 잡지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun getWeather(memberId: Long): WeatherForecast? =
        findSettingOrDefault(memberId).regionCode?.let { weatherProvider.getForecast(it) }

    override fun getMonth(
        memberId: Long,
        reqDto: CalendarMonthReqDto,
    ): CalendarMonthResDto {
        val year = reqDto.year ?: throw ExpectedException("year는 필수입니다.", HttpStatus.BAD_REQUEST)
        val month = reqDto.month ?: throw ExpectedException("month는 필수입니다.", HttpStatus.BAD_REQUEST)
        val targetMonth = resolveTargetYearMonth(year, month)
        val zone = clock.zone
        val currentMonth = YearMonth.now(clock)
        if (!isWithinMonthRange(targetMonth, currentMonth)) {
            throw ExpectedException(
                "조회 가능한 범위는 현재 월 기준 전후 ${CALENDAR_MONTH_RANGE_LIMIT}개월입니다.",
                HttpStatus.BAD_REQUEST,
            )
        }

        val setting = findSettingOrDefault(memberId)
        val integrated = isCalendarIntegrated(setting.enabled, consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION))

        val events =
            if (integrated) {
                val monthStart = targetMonth.atDay(1).atStartOfDay(zone).toInstant()
                val nextMonthStart =
                    targetMonth
                        .plusMonths(1)
                        .atDay(1)
                        .atStartOfDay(zone)
                        .toInstant()
                calendarEventRepository
                    .findAllByMemberIdAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(
                        memberId,
                        monthStart,
                        nextMonthStart,
                    ).map { it.toResDto() }
            } else {
                emptyList()
            }

        val routines = routineService.listRoutines(memberId)
        val days = assembleCalendarDays(targetMonth, events, routines, zone)

        return CalendarMonthResDto(
            year = targetMonth.year,
            month = targetMonth.monthValue,
            calendarIntegrated = integrated,
            days = days,
        )
    }

    override fun listWeatherRegions(): List<WeatherRegionResDto> =
        KmaRegionGrid.supportedRegions().map { region ->
            WeatherRegionResDto(
                code = region.code,
                sido = region.sido,
                name = region.name,
            )
        }

    private fun isIntegrated(memberId: Long): Boolean =
        isCalendarIntegrated(
            findSettingOrDefault(memberId).enabled,
            consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION),
        )

    private fun findTodayEvents(memberId: Long): List<CalendarEventResDto> {
        val zone = clock.zone
        val today = LocalDate.now(clock)
        return calendarEventRepository
            .findAllByMemberIdAndStartAtBetween(
                memberId,
                today.atStartOfDay(zone).toInstant(),
                today.plusDays(1).atStartOfDay(zone).toInstant(),
            ).map { it.toResDto() }
    }

    private fun findSettingOrDefault(memberId: Long): CalendarSyncSetting =
        calendarSyncSettingRepository.findByMemberId(memberId) ?: CalendarSyncSetting(memberId = memberId)

    // 설정 행이 없는 회원이 연달아 저장해도 유일 제약에 걸려 실패하지 않도록, 없을 때만 upsert로 기본값 행을 만들고 다시 읽는다.
    private fun findOrCreateSetting(memberId: Long): CalendarSyncSetting {
        calendarSyncSettingRepository.findByMemberId(memberId)?.let { return it }
        calendarSyncSettingRepository.insertDefaultIfAbsent(memberId)
        return requireNotNull(calendarSyncSettingRepository.findByMemberId(memberId))
    }
}

private fun CalendarSyncSetting.toResDto() = CalendarSettingResDto(enabled = enabled, regionCode = regionCode)
