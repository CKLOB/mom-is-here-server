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
    private val manualEventsProperties: AiManualEventsProperties,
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
        // 연동을 끄면 휴대폰에서 온 일정을 지우고 직접 적은 일정과 지역 설정만 남긴다.
        if (!reqDto.enabled) {
            calendarEventRepository.deleteAllByMemberIdAndSource(memberId, CalendarEventSource.DEVICE)
        }
        return calendarSyncSettingRepository.save(setting).toResDto()
    }

    @Transactional
    override fun addEvent(
        memberId: Long,
        reqDto: CreateCalendarEventReqDto,
    ): CalendarEventResDto {
        // 앱은 휴대폰 캘린더에서 읽은 일정에만 externalId를 보낸다.
        val externalId = reqDto.externalId?.trim()?.takeIf { it.isNotEmpty() }
        if (externalId == null) {
            requireValidPeriod(reqDto.startAt, reqDto.endAt)
            return calendarEventRepository
                .save(
                    CalendarEvent(
                        memberId = memberId,
                        title = reqDto.title,
                        startAt = reqDto.startAt,
                        endAt = reqDto.endAt,
                        allDay = reqDto.allDay,
                        location = normalizeLocation(reqDto.location),
                        source = CalendarEventSource.MANUAL,
                    ),
                ).toResDto()
        }
        val setting = findSettingOrDefault(memberId)
        if (!setting.enabled) {
            throw ExpectedException("캘린더 연동이 꺼져 있습니다. 먼저 켜 주세요.", HttpStatus.FORBIDDEN)
        }
        consentService.requireAgreed(memberId, ConsentType.CALENDAR_INTEGRATION)
        val existing = calendarEventRepository.findByMemberIdAndExternalId(memberId, externalId)
        val event =
            if (existing != null) {
                existing.update(reqDto.title, reqDto.startAt, reqDto.endAt, reqDto.allDay, clock.zone)
                calendarEventRepository.save(existing)
            } else {
                calendarEventRepository.save(
                    CalendarEvent(
                        memberId = memberId,
                        title = reqDto.title,
                        startAt = reqDto.startAt,
                        endAt = reqDto.endAt,
                        externalId = externalId,
                        allDay = reqDto.allDay,
                        source = CalendarEventSource.DEVICE,
                    ),
                )
            }
        return event.toResDto()
    }

    @Transactional
    override fun updateEvent(
        memberId: Long,
        eventId: Long,
        reqDto: UpdateCalendarEventReqDto,
    ): CalendarEventResDto {
        val event = findOwnEvent(memberId, eventId)
        if (event.externalId != null) {
            throw ExpectedException("휴대폰에서 온 일정은 휴대폰 캘린더에서 고쳐 주세요.", HttpStatus.CONFLICT)
        }
        requireValidPeriod(reqDto.startAt, reqDto.endAt)
        event.update(reqDto.title, reqDto.startAt, reqDto.endAt, reqDto.allDay, clock.zone)
        event.location = normalizeLocation(reqDto.location)
        event.source = CalendarEventSource.MANUAL
        return event.toResDto()
    }

    @Transactional
    override fun deleteEvent(
        memberId: Long,
        eventId: Long,
    ) = calendarEventRepository.delete(findOwnEvent(memberId, eventId))

    @Transactional
    override fun changeCompletion(
        memberId: Long,
        eventId: Long,
        completedAt: Instant?,
    ): CalendarEventResDto {
        val event = findOwnEvent(memberId, eventId)
        if (event.source == CalendarEventSource.DEVICE && !isIntegrated(memberId)) throw eventNotFound()
        event.completedAt = completedAt?.let { event.completedAt ?: it }
        return event.toResDto()
    }

    override fun findEvent(
        memberId: Long,
        eventId: Long,
    ): CalendarEventResDto? = calendarEventRepository.findByIdAndMemberId(eventId, memberId)?.toResDto()

    // 날씨 제공자를 기다리는 동안 DB 커넥션을 잡지 않는다. 조회는 각자 짧은 트랜잭션으로 끝난다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun getToday(memberId: Long): TodayResDto {
        val setting = findSettingOrDefault(memberId)
        val integrated = isCalendarIntegrated(setting.enabled, consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION))

        val events = findTodayEvents(memberId, integrated)

        val language = memberService.findLanguage(memberId)
        val weather =
            setting.regionCode?.let { weatherProvider.getForecast(it) }?.let { forecast ->
                forecast.copy(summary = localizeWeatherSummary(forecast.summary, language))
            }
        return TodayResDto(calendarIntegrated = integrated, events = events, weather = weather)
    }

    override fun canUseForAi(
        memberId: Long,
        source: CalendarEventSource,
    ): Boolean = source in findSourcesForAi(isIntegrated(memberId))

    override fun getTodayEvents(memberId: Long): List<CalendarEventResDto>? {
        val today = LocalDate.now(clock)
        val sources = findSourcesForAi(isIntegrated(memberId)).ifEmpty { return null }
        return findOverlapping(memberId, today, today.plusDays(1), sources)
    }

    override fun findEventStartTimes(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ): List<Instant>? = if (isIntegrated(memberId)) calendarEventRepository.findStartTimes(memberId, from, toExclusive) else null

    override fun getUpcomingEvents(
        memberId: Long,
        days: Long,
    ): UpcomingEventsResDto {
        val integrated = isIntegrated(memberId)
        val sources =
            findSourcesForAi(integrated).ifEmpty { return UpcomingEventsResDto(calendarIntegrated = false, events = emptyList()) }
        val today = LocalDate.now(clock)
        val events =
            calendarEventRepository.findTop50ByMemberIdAndSourceInAndEndAtAfterAndStartAtBeforeOrderByStartAtAsc(
                memberId,
                sources,
                today.atStartOfDay(clock.zone).toInstant(),
                today.plusDays(days).atStartOfDay(clock.zone).toInstant(),
            )
        return UpcomingEventsResDto(calendarIntegrated = true.takeIf { integrated }, events = events.map { it.toResDto() })
    }

    override fun findEvents(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ): List<CalendarEventResDto>? {
        val sources = findSourcesForAi(isIntegrated(memberId)).ifEmpty { return null }
        return calendarEventRepository
            .findAllByMemberIdAndSourceInAndStartAtGreaterThanEqualAndStartAtLessThanOrderByStartAtAsc(
                memberId,
                sources,
                from,
                toExclusive,
            ).map { it.toResDto() }
    }

    // 날씨 제공자를 기다리는 동안 DB 커넥션을 잡지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun getWeather(memberId: Long): WeatherForecast? =
        findSettingOrDefault(memberId).regionCode?.let { weatherProvider.getForecast(it) }

    override fun findVisibleEvents(
        memberId: Long,
        from: LocalDate,
        toExclusive: LocalDate,
    ): List<CalendarEventResDto> = findVisibleEvents(memberId, from, toExclusive, isIntegrated(memberId))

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

        val events = findVisibleEvents(memberId, targetMonth.atDay(1), targetMonth.plusMonths(1).atDay(1), integrated)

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

    override fun isIntegrated(memberId: Long): Boolean =
        isCalendarIntegrated(
            findSettingOrDefault(memberId).enabled,
            consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION),
        )

    private fun findTodayEvents(
        memberId: Long,
        integrated: Boolean,
    ): List<CalendarEventResDto> {
        val today = LocalDate.now(clock)
        return findVisibleEvents(memberId, today, today.plusDays(1), integrated)
    }

    /** 회원 본인에게 보여 줄 일정. 직접 적은 일정은 늘 보이고 휴대폰 일정은 연동과 동의가 있을 때만 읽는다. */
    private fun findVisibleEvents(
        memberId: Long,
        from: LocalDate,
        toExclusive: LocalDate,
        integrated: Boolean,
    ): List<CalendarEventResDto> =
        findOverlapping(
            memberId,
            from,
            toExclusive,
            if (integrated) CalendarEventSource.entries else listOf(CalendarEventSource.MANUAL),
        )

    /** AI에 쓸 수 있는 일정의 출처. 비어 있으면 AI는 일정을 볼 수 없다. */
    private fun findSourcesForAi(integrated: Boolean): List<CalendarEventSource> =
        when {
            integrated -> CalendarEventSource.entries
            manualEventsProperties.enabled -> listOf(CalendarEventSource.MANUAL)
            else -> emptyList()
        }

    private fun findOverlapping(
        memberId: Long,
        from: LocalDate,
        toExclusive: LocalDate,
        sources: List<CalendarEventSource>,
    ): List<CalendarEventResDto> =
        calendarEventRepository
            .findOverlapping(
                memberId,
                from.atStartOfDay(clock.zone).toInstant(),
                toExclusive.atStartOfDay(clock.zone).toInstant(),
                sources,
            ).map { it.toResDto() }

    private fun findOwnEvent(
        memberId: Long,
        eventId: Long,
    ): CalendarEvent =
        calendarEventRepository.findByIdAndMemberId(eventId, memberId)
            ?: throw eventNotFound()

    private fun eventNotFound() = ExpectedException("일정을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)

    private fun requireValidPeriod(
        startAt: Instant,
        endAt: Instant,
    ) {
        if (endAt.isBefore(startAt)) throw ExpectedException("종료 시각은 시작 시각보다 앞설 수 없습니다.", HttpStatus.BAD_REQUEST)
    }

    private fun normalizeLocation(location: String?): String? = location?.trim()?.takeIf { it.isNotEmpty() }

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
