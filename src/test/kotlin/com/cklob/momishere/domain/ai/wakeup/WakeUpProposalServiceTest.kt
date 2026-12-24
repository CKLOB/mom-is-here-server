package com.cklob.momishere.domain.ai.wakeup

import com.cklob.momishere.domain.ai.action.ActionCommand
import com.cklob.momishere.domain.ai.action.ActionResult
import com.cklob.momishere.domain.ai.action.ActionStatus
import com.cklob.momishere.domain.ai.action.AiActionProperties
import com.cklob.momishere.domain.ai.action.AiActionService
import com.cklob.momishere.domain.ai.action.DEVICE_WINDOW
import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.action.DeviceResult
import com.cklob.momishere.domain.ai.action.DeviceResultReqDto
import com.cklob.momishere.domain.ai.action.EventActions
import com.cklob.momishere.domain.ai.action.EventOrTaskPicker
import com.cklob.momishere.domain.ai.action.FakeActions
import com.cklob.momishere.domain.ai.action.FakeRequests
import com.cklob.momishere.domain.ai.action.TaskActions
import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarEventSource
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.notification.NotificationIntensity
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.NotificationSetting
import com.cklob.momishere.domain.notification.Platform
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.toResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import jakarta.validation.Validation
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import org.springframework.test.util.ReflectionTestUtils
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ME = 1L
private const val OTHER = 2L
private val ALARM = setOf(DeviceCapability.ALARM)
private val CONFIRM = ActionCommand("CONFIRM")
private val CANCEL = ActionCommand("CANCEL")

private fun kst(at: String): Instant = LocalDateTime.parse(at).atZone(KST).toInstant()

/** 내일 일정에 맞춰 깨워줄지 먼저 묻기 (#292). 알람은 실제 [AiActionService]로 폰에 맡긴다. */
class WakeUpProposalServiceTest {
    private var now = kst("2026-12-24T20:02")
    private val clock =
        object : Clock() {
            override fun instant() = now

            override fun getZone(): ZoneId = KST

            override fun withZone(zone: ZoneId) = this
        }

    private data class Sent(
        val memberId: Long,
        val dedupKey: String,
        val body: String,
        val deepLink: String?,
    )

    private val events = mutableListOf<CalendarEventResDto>()
    private var integrated = true
    private var manualEvents = false
    private var enabled = true
    private var paused = false
    private val sent = mutableListOf<Sent>()
    private val pushes = mutableListOf<TxState>()

    private val calendarService =
        mock(CalendarService::class.java) {
            when (it.method.name) {
                "isIntegrated" -> integrated
                "canUseForAi" -> canUseForAi(it.getArgument(1))
                "findEvent" -> events.find { e -> it.getArgument<Long>(0) == ME && e.id == it.getArgument<Long>(1) }
                "findEvents" ->
                    events
                        .filter { e -> it.getArgument<Long>(0) == ME && e.startAt >= it.getArgument(1) && e.startAt < it.getArgument(2) }
                        .sortedBy { e -> e.startAt }
                        .filter { e -> canUseForAi(e.source) }
                        .takeIf { integrated || manualEvents }
                else -> null
            }
        }

    private fun canUseForAi(source: CalendarEventSource) = integrated || (manualEvents && source == CalendarEventSource.MANUAL)

    private val notificationService =
        mock(NotificationService::class.java) {
            when (it.method.name) {
                "findWakeUpProposalMemberIds" -> if (enabled) listOf(OTHER, ME) else emptyList()
                "getSetting" ->
                    NotificationSetting(ME, wakeUpProposalEnabled = enabled, intensity = NotificationIntensity.MEDIUM).toResDto()
                "canSendWakeUpProposal" -> canSend(it.getArgument(0), it.getArgument(1))
                "saveWakeUpProposal" -> {
                    sent += Sent(it.getArgument(0), it.getArgument(1), it.getArgument(3), it.getArgument(4))
                    PushMessage(mapOf("t" to Platform.IOS), "엄빠", it.getArgument(3), emptyMap())
                }
                "sendPush" -> {
                    pushes += currentTxState()
                    null
                }
                else -> null
            }
        }

    private fun canSend(
        memberId: Long,
        dedupKey: String,
    ) = enabled && !paused && sent.none { it.memberId == memberId && it.dedupKey == dedupKey }

    private val actions = FakeActions()
    private val proposals = FakeProposals()
    private val actionService = actionService(device = true)
    private val service = service(actionService)
    private var count = 0

    private fun actionService(device: Boolean): AiActionService {
        val validator = Validation.buildDefaultValidatorFactory().validator
        val eventActions = EventActions(calendarService, validator, clock)
        val taskActions = TaskActions(mock(RoutineService::class.java), validator, clock)
        return AiActionService(
            actionRepository = actions,
            requestRepository = FakeRequests(),
            handlers = listOf(eventActions, taskActions),
            eventOrTaskPicker = EventOrTaskPicker(eventActions, taskActions, clock),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            properties = AiActionProperties(enabled = true, device = device),
            clock = clock,
        )
    }

    private fun service(actionService: AiActionService) =
        WakeUpProposalService(
            proposalRepository = proposals,
            actionRepository = actions,
            aiActionService = actionService,
            calendarService = calendarService,
            notificationService = notificationService,
            memberService = mock(MemberService::class.java).apply { given(findLanguage(anyLong())).willReturn(MemberLanguage.KO) },
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            clock = clock,
        )

    private fun addEvent(
        start: String = "2026-12-25T09:00",
        title: String = "면접",
        allDay: Boolean = false,
        source: CalendarEventSource = CalendarEventSource.DEVICE,
    ) = CalendarEventResDto(100L + events.size, title, kst(start), kst(start).plusSeconds(3600), allDay = allDay, source = source)
        .also { events += it }

    /** 면접 제안 하나를 보내고 ID를 준다. */
    private fun propose(): Long {
        addEvent()
        service.proposeAll()
        return requireNotNull(proposals.rows.single().id)
    }

    private fun accept(
        id: Long,
        time: String? = null,
        capabilities: Set<DeviceCapability>? = ALARM,
        memberId: Long = ME,
    ) = service.accept(memberId, id, time?.let(LocalTime::parse), capabilities)

    private fun answer(
        id: Long,
        vararg commands: ActionCommand,
        key: String = "chat:${count++}",
    ) = service.answer(ME, id, key, commands.toList(), ALARM)

    private fun report(
        result: ActionResult,
        deviceResult: DeviceResult = DeviceResult.SUCCESS,
    ) = actionService.reportDevice(ME, requireNotNull(result.actionId), DeviceResultReqDto(deviceResult))

    private fun statusOf(id: Long) = service.find(ME, id).status

    private fun assertNotFound(block: () -> Unit) =
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { block() }.status)

    // 제안하기

    @Test
    fun `내일 첫 시간 일정의 두 시간 전에 깨워줄지 하루 한 번만 묻고 알람은 맞추지 않는다`() {
        addEvent("2026-12-24T21:00", "저녁 약속")
        addEvent("2026-12-25T00:00", "성탄절", allDay = true)
        addEvent("2026-12-25T11:00", "병원")
        addEvent("2026-12-25T08:00", "은행").also { events[events.lastIndex] = it.copy(completedAt = now) }
        addEvent("2026-12-25T09:00", "면접")
        addEvent("2026-12-26T08:00", "여행")

        repeat(3) {
            service.proposeAll()
            now = now.plusSeconds(600)
        }

        val id = proposals.rows.single().id
        assertEquals(
            listOf(Sent(ME, "WAKE_UP:2026-12-25", "내일 09:00에 '면접' 일정이 있어요. 07:00에 깨워 줄까요?", "/wake-up-proposals/$id")),
            sent.toList(),
        )
        assertEquals(listOf(TxState.NONE), pushes)
        assertTrue(actions.rows.isEmpty())
    }

    @Test
    fun `끄거나 쉬는 중이거나 연동과 동의가 없거나 폰 명령이 꺼져 있으면 묻지 않는다`() {
        addEvent()

        integrated = false
        service.proposeAll()
        integrated = true
        paused = true
        service.proposeAll()
        paused = false
        enabled = false
        service.proposeAll()
        enabled = true
        service(actionService(device = false)).proposeAll()

        assertTrue(proposals.rows.isEmpty() && sent.isEmpty())
        // 쉬는 시간이 끝나면 그때 묻는다.
        service.proposeAll()
        assertEquals(1, sent.size)
    }

    @Test
    fun `그 일정 앞에 이미 맞춘 알람이 있으면 묻지 않는다`() {
        addEvent()
        val waiting =
            actionService.execute(ME, "r", listOf(ActionCommand("SET_ALARM", date = "2026-12-25", time = "06:30")), ALARM).single()
        report(waiting)

        service.proposeAll()
        assertTrue(proposals.rows.isEmpty())
        actionService.undo(ME, requireNotNull(waiting.actionId)).let(::report)

        service.proposeAll()
        assertEquals(1, proposals.rows.size)
    }

    @Test
    fun `일정 뒤나 오늘 밤에 울리는 알람은 깨우는 알람으로 보지 않는다`() {
        addEvent()
        listOf("2026-12-24" to "23:00", "2026-12-25" to "10:00").forEach { (date, time) ->
            report(actionService.execute(ME, date, listOf(ActionCommand("SET_ALARM", date = date, time = time)), ALARM).single())
        }

        service.proposeAll()

        assertEquals(1, proposals.rows.size)
    }

    @Test
    fun `한 회원이 실패해도 나머지에게는 묻고 지난 제안은 지운다`() {
        addEvent()
        given(calendarService.findEvents(OTHER, kst("2026-12-25T00:00"), kst("2026-12-26T00:00"))).willThrow(IllegalStateException("down"))
        proposals.save(WakeUpProposal(ME, 1L, "옛 일정", kst("2026-12-23T09:00"), kst("2026-12-23T07:00"), now))

        service.proposeAll()

        assertEquals(listOf("면접"), proposals.rows.map { it.eventTitle })
    }

    // 버튼으로 답하기

    @Test
    fun `수락하면 폰 명령 흐름으로 알람을 맡기고 폰이 맞춘 뒤에만 DONE이다`() {
        val id = propose()
        assertEquals(ProposalStatus.OPEN, statusOf(id))

        val waiting = accept(id)

        assertEquals(ActionStatus.WAITING_DEVICE, waiting.status)
        assertEquals(kst("2026-12-25T07:00"), waiting.device?.at)
        assertEquals("면접", waiting.device?.label)
        assertEquals(ProposalStatus.ACCEPTED, statusOf(id))
        report(waiting)
        val found = service.find(ME, id)
        assertEquals(ProposalStatus.ACCEPTED, found.status)
        assertEquals(ActionStatus.DONE, found.action?.status)
        assertEquals(waiting.actionId, found.action?.actionId)
    }

    @Test
    fun `두 번 눌러도 알람은 하나다`() {
        val id = propose()

        val first = accept(id)
        val second = accept(id, time = "07:30")

        assertEquals(first.actionId, second.actionId)
        assertEquals(1, actions.rows.size)
    }

    @Test
    fun `시각을 바꿔 수락할 수 있고 지났거나 일정 뒤인 시각은 받지 않는다`() {
        val id = propose()

        listOf("09:00", "10:00").forEach {
            assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { accept(id, time = it) }.status)
        }
        now = kst("2026-12-25T06:00")
        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { accept(id, time = "05:30") }.status)
        assertTrue(actions.rows.isEmpty())

        assertEquals(kst("2026-12-25T07:30"), accept(id, time = "07:30").device?.at)
    }

    @Test
    fun `폰이 맞추지 못했거나 알람을 못 쓰는 앱이면 제안이 남아 다시 수락할 수 있다`() {
        val id = propose()

        listOf(null, emptySet<DeviceCapability>()).forEach {
            assertEquals(ActionStatus.NOT_ALLOWED, accept(id, capabilities = it).status)
            assertEquals(ProposalStatus.OPEN, statusOf(id))
        }
        val denied = accept(id)
        report(denied, DeviceResult.NO_PERMISSION)
        assertEquals(ProposalStatus.OPEN, statusOf(id))
        val expired = accept(id)
        now += DEVICE_WINDOW
        assertEquals(ProposalStatus.OPEN, statusOf(id))
        val last = accept(id)

        assertEquals(3, setOf(denied.actionId, expired.actionId, last.actionId).size)
        assertEquals(ActionStatus.WAITING_DEVICE, last.status)
    }

    @Test
    fun `거절하면 다시 수락할 수 없다`() {
        val id = propose()

        repeat(2) { assertEquals(ProposalStatus.DECLINED, service.decline(ME, id).status) }

        assertEquals(ActionStatus.NOT_ALLOWED, accept(id).status)
        assertTrue(actions.rows.isEmpty())
    }

    @Test
    fun `수락한 뒤에 온 거절은 알람을 바꾸지 않는다`() {
        val id = propose()
        accept(id)

        assertEquals(ProposalStatus.ACCEPTED, service.decline(ME, id).status)
        assertNull(proposals.rows.single().declinedAt)
    }

    @Test
    fun `일정이 바뀌거나 지워지거나 연동과 동의나 설정을 끄거나 시간이 지나면 옛 제안은 쓰지 못한다`() {
        val id = propose()
        val event = events.single()

        fun assertClosed(change: () -> Unit) {
            change()
            assertEquals(ProposalStatus.EXPIRED, statusOf(id))
            assertEquals(ActionStatus.NOT_ALLOWED, accept(id).status)
            assertNull(service.findAsk(ME, id))
            assertEquals(ActionStatus.NOT_ALLOWED, answer(id, CONFIRM).single().status)
            assertNull(service.takeForCall(ME))
            events.clear()
            events += event
            integrated = true
            enabled = true
            assertEquals(ProposalStatus.OPEN, statusOf(id))
        }
        assertClosed { events[0] = event.copy(startAt = kst("2026-12-25T10:00")) }
        assertClosed { events[0] = event.copy(title = "면접 연습") }
        assertClosed { events[0] = event.copy(allDay = true) }
        assertClosed { events[0] = event.copy(completedAt = now) }
        assertClosed { events.clear() }
        assertClosed { integrated = false }
        assertClosed { enabled = false }
        now = kst("2026-12-25T07:00")
        assertEquals(ProposalStatus.EXPIRED, statusOf(id))
        assertEquals(ActionStatus.NOT_ALLOWED, accept(id).status)
        assertTrue(actions.rows.isEmpty())
    }

    @Test
    fun `직접 적은 일정을 AI에 쓰면 연동하지 않아도 그 일정으로만 묻고 답을 받는다`() {
        integrated = false
        manualEvents = true
        addEvent(start = "2026-12-25T08:00", title = "휴대폰 회의")
        addEvent(source = CalendarEventSource.MANUAL)

        service.proposeAll()

        val proposal = proposals.rows.single()
        assertEquals("면접", proposal.eventTitle)
        assertEquals(ProposalStatus.OPEN, statusOf(requireNotNull(proposal.id)))
    }

    @Test
    fun `직접 적은 일정을 AI에 써도 휴대폰 일정의 제안은 동의를 철회하면 쓰지 못한다`() {
        manualEvents = true
        val id = propose()
        assertEquals(ProposalStatus.OPEN, statusOf(id))

        integrated = false

        assertEquals(ProposalStatus.EXPIRED, statusOf(id))
        assertEquals(ActionStatus.NOT_ALLOWED, accept(id).status)
        assertNull(service.takeForCall(ME))
    }

    @Test
    fun `다른 회원의 제안은 보거나 답할 수 없다`() {
        val id = propose()

        assertNotFound { service.find(OTHER, id) }
        assertNotFound { accept(id, memberId = OTHER) }
        assertNotFound { service.decline(OTHER, id) }
        assertNull(service.findAsk(OTHER, id))
        assertNull(service.takeForCall(OTHER))
        assertEquals(ActionStatus.NOT_ALLOWED, service.answer(OTHER, id, "k", listOf(CONFIRM), ALARM).single().status)
        assertEquals(ProposalStatus.OPEN, statusOf(id))
        assertTrue(actions.rows.isEmpty())
    }

    // 채팅에서 답하기

    @Test
    fun `응이라고 하면 제안한 시각에 맞추고 같은 요청이 다시 와도 하나만 맞춘다`() {
        val id = propose()
        assertEquals("내일 09:00에 '면접' 일정이 있어요. 07:00에 깨워 줄까요?", service.findAsk(ME, id))

        val first = answer(id, CONFIRM, key = "chat:same").single()

        assertEquals(kst("2026-12-25T07:00"), first.device?.at)
        assertNull(service.findAsk(ME, id))
        assertEquals(first.actionId, actionService.findResults(ME, "chat:same")?.single()?.actionId)
        assertEquals(1, actions.rows.size)
    }

    @Test
    fun `응은 앞서 물어본 다른 일을 확인하지 않는다`() {
        val id = propose()
        val ask = actionService.execute(ME, "other", listOf(ActionCommand("CANCEL_ALARM", all = true)), ALARM).single()
        assertEquals(ActionStatus.NEEDS_CONFIRM, ask.status)

        val results = answer(id, CONFIRM)

        assertEquals(listOf("SET_ALARM"), results.map { it.kind })
    }

    @Test
    fun `다른 시각을 말하면 그 시각에만 맞추고 제안에 답한 것으로 본다`() {
        val id = propose()

        val results = answer(id, CONFIRM, ActionCommand("SET_ALARM", time = "07:30"))

        assertEquals(kst("2026-12-25T07:30"), results.single().device?.at)
        assertEquals(ProposalStatus.ACCEPTED, statusOf(id))
        assertNull(service.takeForCall(ME))
    }

    @Test
    fun `아니라고 하면 거절하고 함께 시킨 다른 일은 한다`() {
        val id = propose()

        val results = answer(id, CANCEL, ActionCommand("OPEN_APP"))

        assertEquals(listOf("CANCEL" to ActionStatus.DONE, "OPEN_APP" to ActionStatus.NOT_ALLOWED), results.map { it.kind to it.status })
        assertEquals(ProposalStatus.DECLINED, statusOf(id))
        assertTrue(actions.rows.isEmpty())
    }

    @Test
    fun `제안과 관계없는 말이면 제안은 그대로 남는다`() {
        val id = propose()

        answer(id, ActionCommand("OPEN_APP"))

        assertEquals(ProposalStatus.OPEN, statusOf(id))
        assertNotNull(service.takeForCall(ME))
    }

    // 통화

    @Test
    fun `통화에서는 한 번만 꺼내고 답한 제안은 꺼내지 않는다`() {
        val id = propose()

        val taken = service.takeForCall(ME)

        assertEquals("면접", taken?.title)
        assertEquals("2026-12-25T09:00+09:00", taken?.eventAt.toString())
        assertEquals("2026-12-25T07:00+09:00", taken?.wakeAt.toString())
        assertNull(service.takeForCall(ME))
        // 통화에서 꺼냈어도 버튼으로는 답할 수 있다.
        assertEquals(ProposalStatus.OPEN, statusOf(id))
    }

    @Test
    fun `맞춘 알람을 되돌려도 통화에서 다시 묻지 않는다`() {
        val id = propose()
        val waiting = accept(id)
        report(waiting)
        now = now.plusSeconds(60)
        report(actionService.undo(ME, requireNotNull(waiting.actionId)))

        assertNull(service.takeForCall(ME))
        assertNotEquals(ProposalStatus.ACCEPTED, statusOf(id))
    }

    // 깨울 시각

    @Test
    fun `깨울 시각은 두 시간 전을 5분 단위로 내리고 전날이거나 정오가 지나면 없다`() {
        fun wake(at: String) = wakeUpTime(kst("2026-12-25T$at"))

        assertEquals(kst("2026-12-25T07:00"), wake("09:00"))
        assertEquals(kst("2026-12-25T07:05"), wake("09:09"))
        assertEquals(kst("2026-12-25T00:00"), wake("02:00"))
        assertEquals(kst("2026-12-25T11:55"), wake("13:59"))
        assertNull(wake("01:59"))
        assertNull(wake("14:00"))
    }

    @Test
    fun `묻는 글은 회원 언어로 쓰고 날이 바뀌면 오늘이라고 한다`() {
        val event = kst("2026-12-25T09:00")
        val wake = kst("2026-12-25T07:00")

        fun ask(
            language: MemberLanguage,
            now: Instant = this.now,
        ) = wakeUpMessage("면접", event, wake, now, language)

        assertEquals("오늘 09:00에 '면접' 일정이 있어요. 07:00에 깨워 줄까요?", ask(MemberLanguage.KO, now + Duration.ofHours(5)))
        assertEquals("You have '면접' at 09:00 tomorrow. Shall I wake you up at 07:00?", ask(MemberLanguage.EN))
        assertEquals("明日09:00に「면접」の予定があります。07:00に起こしましょうか？", ask(MemberLanguage.JA))
    }
}

private class FakeProposals(
    base: WakeUpProposalRepository = mock(WakeUpProposalRepository::class.java),
) : WakeUpProposalRepository by base {
    val rows = mutableListOf<WakeUpProposal>()

    override fun <S : WakeUpProposal> save(entity: S): S {
        ReflectionTestUtils.setField(entity, "id", rows.size + 1L)
        rows += entity
        return entity
    }

    override fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ) = rows.find { it.id == id && it.memberId == memberId }

    override fun findFirstByMemberIdOrderByIdDesc(memberId: Long) = rows.lastOrNull { it.memberId == memberId }

    override fun deleteAllByWakeAtBefore(before: Instant): Int {
        val size = rows.size
        rows.removeIf { it.wakeAt < before }
        return size - rows.size
    }
}
