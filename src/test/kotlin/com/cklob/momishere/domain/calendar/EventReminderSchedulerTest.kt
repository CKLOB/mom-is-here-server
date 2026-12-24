package com.cklob.momishere.domain.calendar

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.Platform
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class EventReminderSchedulerTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val now = at("2026-12-24T13:00")

    /** 저장된 일정. 조회와 잠금이 같은 목록을 본다. */
    private val events = mutableListOf<CalendarEvent>()
    private var allowed = true
    private var weather: () -> WeatherForecast? = { WeatherForecast("11", "비", 4.5, precipitationProbability = 60) }
    private val calls = mutableListOf<Pair<String, TxState>>()
    private val sent = mutableListOf<Triple<Long, String, String>>()

    private val repository =
        mock(CalendarEventRepository::class.java) {
            when (it.method.name) {
                "findAllStartingWithin" ->
                    events.filter { e -> e.startAt > it.getArgument(0) && e.startAt <= it.getArgument<Instant>(1) }.map(::copy)
                "lockById" -> events.find { e -> e.id == it.getArgument<Long>(0) }
                else -> null
            }
        }
    private val calendarService =
        mock(CalendarService::class.java) {
            when (it.method.name) {
                "getSetting" -> CalendarSettingResDto(enabled = true, regionCode = "11")
                "getWeather" -> {
                    calls += "weather" to currentTxState()
                    weather()
                }
                else -> null
            }
        }
    private val consentService = mock(ConsentService::class.java)
    private val notificationService =
        mock(NotificationService::class.java) {
            when (it.method.name) {
                "canSendEventReminder" -> allowed && sent.none { s -> s.second == it.getArgument(1) }
                "saveEventReminder" -> {
                    calls += "save" to currentTxState()
                    sent += Triple(it.getArgument(0), it.getArgument(1), it.getArgument(3))
                    PushMessage(mapOf("t" to Platform.IOS), "엄빠", it.getArgument(3), emptyMap())
                }
                "sendPush" -> {
                    calls += "push" to currentTxState()
                    null
                }
                else -> null
            }
        }
    private val scheduler =
        EventReminderScheduler(
            repository,
            calendarService,
            consentService,
            mock(MemberService::class.java).apply { given(findLanguage(anyLong())).willReturn(MemberLanguage.KO) },
            notificationService,
            TransactionTemplate(InMemoryTransactionManager()),
            Clock.fixed(now, zone),
        )

    @Test
    fun `장소가 있는 직접 적은 일정은 날씨와 함께 한 번만 알리고 날씨와 푸시는 트랜잭션 밖에서 부른다`() {
        events += event(5L, location = "강남역")

        repeat(2) { scheduler.sendDue() }

        assertEquals(
            listOf(
                Triple(1L, "EVENT:5:${at("2026-12-24T14:00").epochSecond}", "14:00에 '치과' 일정이 있어요.\n우리 동네 날씨: 비 4.5°C, 강수확률 60%"),
            ),
            sent.toList(),
        )
        assertEquals(listOf("weather" to TxState.NONE, "save" to TxState.WRITABLE, "push" to TxState.NONE), calls)
    }

    @Test
    fun `날씨가 없거나 실패해도 알리고 장소가 없으면 날씨를 부르지 않는다`() {
        events += event(1L, location = "강남역")
        weather = { null }
        scheduler.sendDue()
        events += event(2L, location = "강남역")
        weather = { throw IllegalStateException("down") }
        scheduler.sendDue()
        calls.clear()
        events += event(3L)
        scheduler.sendDue()

        assertEquals(List(3) { "14:00에 '치과' 일정이 있어요." }, sent.map { it.third })
        assertEquals(emptyList(), calls.filter { it.first == "weather" })
    }

    @Test
    fun `알림을 만드는 사이 지우거나 시각을 옮긴 일정은 보내지 않고 옮긴 시각이 되면 다시 알린다`() {
        events += event(1L, location = "강남역")
        weather = {
            events.clear()
            null
        }
        scheduler.sendDue()
        assertEquals(emptyList(), sent)

        events += event(2L, location = "강남역")
        weather = {
            events.single().startAt = at("2026-12-24T13:30")
            null
        }
        scheduler.sendDue()
        assertEquals(emptyList(), sent)

        scheduler.sendDue()
        assertEquals(listOf("13:30에 '치과' 일정이 있어요."), sent.map { it.third })
    }

    @Test
    fun `휴대폰 일정은 연동과 동의가 모두 있을 때만 알리고 직접 적은 일정은 늘 알린다`() {
        events += event(1L)
        events += event(2L, source = CalendarEventSource.DEVICE)

        scheduler.sendDue()
        assertEquals(listOf(1L), sent.map { it.second.split(":")[1].toLong() })

        given(consentService.isAgreed(1L, ConsentType.CALENDAR_INTEGRATION)).willReturn(true)
        scheduler.sendDue()
        assertEquals(listOf(1L, 2L), sent.map { it.second.split(":")[1].toLong() })
    }

    @Test
    fun `종일 일정과 0시에 시작하는 일정과 알림을 쉬는 회원의 일정은 알리지 않는다`() {
        events += event(1L).apply { allDay = true }
        scheduler.sendDue()

        events.clear()
        events += event(2L, location = "강남역")
        allowed = false
        scheduler.sendDue()

        assertEquals(emptyList(), sent)
        assertEquals(emptyList(), calls)
        assertEquals(false, isRemindable(event(3L, start = "2026-12-25T00:00"), at("2026-12-24T23:00"), zone))
    }

    @Test
    fun `완료한 일정은 알리지 않고 알림을 만드는 사이 완료해도 보내지 않는다`() {
        events += event(1L).apply { completedAt = now }
        scheduler.sendDue()
        events += event(2L, location = "강남역")
        weather = {
            events.last().completedAt = now
            null
        }
        scheduler.sendDue()
        assertEquals(emptyList(), sent)

        events.last().completedAt = null
        weather = { null }
        scheduler.sendDue()
        assertEquals(1, sent.size)
    }

    @Test
    fun `한 일정이 실패해도 다음 일정은 알린다`() {
        events += event(1L, memberId = 9L, source = CalendarEventSource.DEVICE)
        events += event(2L)
        given(consentService.isAgreed(9L, ConsentType.CALENDAR_INTEGRATION)).willThrow(IllegalStateException("down"))

        scheduler.sendDue()

        assertEquals(listOf(1L), sent.map { it.first })
    }

    private fun event(
        id: Long,
        memberId: Long = 1L,
        start: String = "2026-12-24T14:00",
        location: String? = null,
        source: CalendarEventSource = CalendarEventSource.MANUAL,
    ) = CalendarEvent(memberId, "치과", at(start), at(start).plusSeconds(3600), location = location, source = source, id = id)

    private fun copy(e: CalendarEvent) =
        CalendarEvent(
            e.memberId,
            e.title,
            e.startAt,
            e.endAt,
            e.externalId,
            e.allDay,
            e.location,
            e.source,
            e.createdAt,
            e.completedAt,
            e.id,
        )

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(ZoneId.of("Asia/Seoul")).toInstant()
}
