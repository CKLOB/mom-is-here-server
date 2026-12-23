package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.domain.notification.saveThenPush
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant

private val REMIND_BEFORE: Duration = Duration.ofHours(1)

/** 한 시간 안에 시작하는 일정을 알린다. 쉬는 시간이라 못 보낸 일정은 시작하기 전까지 다시 본다 (docs/spec/calendar-event.md). */
@Component
class EventReminderScheduler(
    private val calendarEventRepository: CalendarEventRepository,
    private val calendarService: CalendarService,
    private val consentService: ConsentService,
    private val memberService: MemberService,
    private val notificationService: NotificationService,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 정각에 도는 잔소리와 하루 한도를 함께 세므로 30초 비켜 돈다.
    @Scheduled(cron = "30 */5 * * * *")
    fun sendDue() {
        val now = clock.instant()
        calendarEventRepository.findAllStartingWithin(now, now + REMIND_BEFORE).forEach {
            try {
                remind(it, now)
            } catch (e: Exception) {
                log.warn("Failed to send event reminder memberId={} eventId={}", it.memberId, it.id, e)
            }
        }
    }

    // 날씨와 푸시를 기다리는 동안 DB 커넥션을 잡지 않는다. 그 사이 수정·삭제될 수 있어 저장할 때 잠그고 다시 본다.
    private fun remind(
        event: CalendarEvent,
        now: Instant,
    ) {
        if (!canRemind(event, now)) return
        val memberId = event.memberId
        val language = memberService.findLanguage(memberId)
        val weather = if (event.location == null) null else findWeather(memberId)
        transactionTemplate.saveThenPush(notificationService) {
            val push =
                calendarEventRepository
                    .lockById(requireNotNull(event.id))
                    ?.takeIf { it.startAt == event.startAt && canRemind(it, now) }
                    ?.let {
                        notificationService.saveEventReminder(
                            memberId = memberId,
                            dedupKey = dedupKey(it),
                            title = defaultNotificationTitle(language),
                            body = eventReminderMessage(it.title, it.startAt, weather, clock.zone, language),
                            now = now,
                        )
                    }
            Unit to listOfNotNull(push)
        }
    }

    private fun canRemind(
        event: CalendarEvent,
        now: Instant,
    ): Boolean =
        isRemindable(event, now, clock.zone) &&
            (event.source == CalendarEventSource.MANUAL || isIntegrated(event.memberId)) &&
            notificationService.canSendEventReminder(event.memberId, dedupKey(event), now)

    private fun isIntegrated(memberId: Long): Boolean =
        isCalendarIntegrated(
            calendarService.getSetting(memberId).enabled,
            consentService.isAgreed(memberId, ConsentType.CALENDAR_INTEGRATION),
        )

    /** 시작 시각을 옮기면 키가 바뀌어 새 시각에 다시 알린다. */
    private fun dedupKey(event: CalendarEvent) = "EVENT:${event.id}:${event.startAt.epochSecond}"

    private fun findWeather(memberId: Long): WeatherForecast? =
        try {
            calendarService.getWeather(memberId)
        } catch (e: Exception) {
            log.warn("Event reminder goes without weather memberId={}", memberId, e)
            null
        }
}
