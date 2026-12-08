package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Service
@Transactional(readOnly = true)
class CalendarServiceImpl(
    private val calendarSyncSettingRepository: CalendarSyncSettingRepository,
    private val calendarEventRepository: CalendarEventRepository,
    private val consentService: ConsentService,
    private val weatherProvider: WeatherProvider,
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
        val setting = calendarSyncSettingRepository.findByMemberId(memberId) ?: CalendarSyncSetting(memberId = memberId)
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
        val event =
            calendarEventRepository.save(
                CalendarEvent(memberId = memberId, title = reqDto.title, startAt = reqDto.startAt, endAt = reqDto.endAt),
            )
        return event.toResDto()
    }

    override fun getToday(memberId: Long): TodayResDto {
        val setting = findSettingOrDefault(memberId)
        val integrated = isCalendarIntegrated(setting.enabled, consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION))

        val events =
            if (integrated) {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                calendarEventRepository
                    .findAllByMemberIdAndStartAtBetween(
                        memberId,
                        today.atStartOfDay(zone).toInstant(),
                        today.plusDays(1).atStartOfDay(zone).toInstant(),
                    ).map { it.toResDto() }
            } else {
                emptyList()
            }

        val weather = setting.regionCode?.let { weatherProvider.getForecast(it) }
        return TodayResDto(calendarIntegrated = integrated, events = events, weather = weather)
    }

    private fun findSettingOrDefault(memberId: Long): CalendarSyncSetting =
        calendarSyncSettingRepository.findByMemberId(memberId) ?: CalendarSyncSetting(memberId = memberId)
}

private fun CalendarSyncSetting.toResDto() = CalendarSettingResDto(enabled = enabled, regionCode = regionCode)
