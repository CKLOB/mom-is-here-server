package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarEventSource
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.CreateCalendarEventReqDto
import com.cklob.momishere.domain.calendar.UpdateCalendarEventReqDto
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.pattern.nextWeekdayDueAt
import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.domain.routine.RepeatDetail
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.routine.UpdateRoutineReqDto
import com.cklob.momishere.domain.shopping.CreateOwnedItemReqDto
import com.cklob.momishere.domain.shopping.CreateShoppingItemReqDto
import com.cklob.momishere.domain.shopping.ItemCategory
import com.cklob.momishere.domain.shopping.ItemSource
import com.cklob.momishere.domain.shopping.OwnedItemResDto
import com.cklob.momishere.domain.shopping.ShoppingItemResDto
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.domain.shopping.UpdateShoppingItemReqDto
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import jakarta.validation.Validation
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import org.springframework.test.util.ReflectionTestUtils
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ME = 1L
private const val OTHER = 2L

/** 한국 시간 2026-12-23 09:00. */
private val START = Instant.parse("2026-12-23T00:00:00Z")

class AiActionServiceTest {
    private var now = START
    private val clock =
        object : Clock() {
            override fun instant() = now

            override fun getZone(): ZoneId = KST

            override fun withZone(zone: ZoneId) = this
        }
    private val calendar = FakeCalendar()
    private val routines = FakeRoutines()
    private val shopping = FakeShopping()
    private val actions = FakeActions()
    private val service = service(enabled = true)
    private var requests = 0

    private fun service(enabled: Boolean): AiActionService {
        val validator = Validation.buildDefaultValidatorFactory().validator
        val events = EventActions(calendar, validator, clock)
        val tasks = TaskActions(routines, validator, clock)
        return AiActionService(
            actionRepository = actions,
            requestRepository = FakeRequests(),
            handlers = listOf(events, tasks, ShoppingActions(shopping, validator), PantryActions(shopping, validator)),
            eventOrTaskPicker = EventOrTaskPicker(events, tasks, clock),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            properties = AiActionProperties(enabled = enabled),
            clock = clock,
        )
    }

    /** 말 한마디. 요청마다 시각이 조금씩 흐른다. */
    private fun say(
        vararg commands: ActionCommand,
        memberId: Long = ME,
        key: String = "r${requests++}",
    ): List<ActionResult> {
        now = now.plusSeconds(1)
        return service.execute(memberId, key, commands.toList())
    }

    private fun sayOne(command: ActionCommand): ActionResult = say(command).single()

    // 추가

    @Test
    fun `일정 추가는 묻지 않고 한국 시간으로 바로 저장한다`() {
        val result = sayOne(ActionCommand("ADD_EVENT", title = "치과", date = "2026-12-24", time = "15:00"))

        assertEquals(ActionStatus.DONE, result.status)
        assertEquals("'치과'(12월 24일 15:00~16:00) 일정을 추가했어요.", result.text)
        assertTrue(result.undoable)
        val event = calendar.events.single()
        assertEquals(Instant.parse("2026-12-24T06:00:00Z"), event.startAt)
        assertEquals(Instant.parse("2026-12-24T07:00:00Z"), event.endAt)
    }

    @Test
    fun `날짜나 시각이 없거나 끝이 앞서면 INVALID이고 저장하지 않는다`() {
        val results =
            say(
                ActionCommand("ADD_EVENT", title = "치과", time = "15:00"),
                ActionCommand("ADD_EVENT", title = "치과", date = "2026-12-24"),
                ActionCommand("ADD_EVENT", title = "치과", date = "2026-12-24", time = "15:00", endTime = "14:00"),
                ActionCommand("ADD_EVENT", date = "2026-12-24", time = "15:00"),
                ActionCommand("ADD_EVENT", title = "가".repeat(101), date = "2026-12-24", time = "15:00"),
            )

        assertEquals(List(5) { ActionStatus.INVALID }, results.map { it.status })
        assertTrue(calendar.events.isEmpty())
        assertTrue(results.all { it.actionId == null && !it.undoable })
    }

    @Test
    fun `할 일 추가는 반복을 말하지 않으면 한 번만 하고 날짜가 없으면 오늘이다`() {
        val dated = sayOne(ActionCommand("ADD_TASK", title = "세탁소 들르기", date = "2026-12-24"))
        val undated = sayOne(ActionCommand("ADD_TASK", title = "택배 부치기"))

        assertEquals("'세탁소 들르기' 할 일을 추가했어요. 한 번만 하고 예정일은 12월 24일이에요.", dated.text)
        assertEquals("'택배 부치기' 할 일을 추가했어요. 한 번만 하고 예정일은 12월 23일이에요.", undated.text)
        assertTrue(routines.items.all { it.oneTime && it.cycleDays == null })
        assertEquals(listOf(24, 23), routines.items.map { it.dueOn()?.dayOfMonth })
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ADD_TASK", title = "빨래", date = "2026-12-22")).status)
    }

    @Test
    fun `완료한 한 번만 할 일은 찾지 못하고 되돌리면 다시 찾는다`() {
        sayOne(ActionCommand("ADD_TASK", title = "세탁소 들르기"))
        val completed = sayOne(ActionCommand("COMPLETE_TASK", title = "세탁소"))
        assertEquals(ActionStatus.DONE, completed.status)
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("DELETE_TASK", title = "세탁소")).status)

        assertEquals(ActionStatus.DONE, service.undo(ME, requireNotNull(completed.actionId)).status)

        assertEquals(ActionStatus.NEEDS_CONFIRM, sayOne(ActionCommand("DELETE_TASK", title = "세탁소")).status)
    }

    @Test
    fun `할 일 추가에 반복 주기가 있으면 그 주기로 반복하고 날짜가 있으면 그날을 예정일로 한다`() {
        val result = sayOne(ActionCommand("ADD_TASK", title = "화분 물 주기", repeatDays = 3))
        assertEquals("'화분 물 주기' 할 일을 추가했어요. 3일마다 반복하고 다음 예정일은 12월 26일이에요.", result.text)
        assertFalse(routines.items.single().oneTime)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ADD_TASK", title = "빨래", repeatDays = 0)).status)
        assertEquals(1, routines.items.size)
    }

    @Test
    fun `반복하는 할 일의 첫 예정일은 말한 날짜다`() {
        val result = sayOne(ActionCommand("ADD_TASK", title = "이불 빨래", date = "2026-12-25", repeatDays = 7))

        assertEquals("'이불 빨래' 할 일을 추가했어요. 매주 반복하고 다음 예정일은 12월 25일이에요.", result.text)
        assertEquals(LocalDate.of(2026, 12, 25), routines.items.single().dueOn())
    }

    // 말로 넣는 반복 요일, 시각, 장소 (#317). 지금은 수요일 09:00이다.

    private fun recycling(
        weekdays: List<String>? = listOf("TUESDAY", "THURSDAY"),
        date: String? = null,
        time: String? = "20:00",
        location: String? = "1층 수거장",
        repeatDays: Int? = null,
    ) = ActionCommand("ADD_TASK", "분리수거", date, time, repeatDays = repeatDays, weekdays = weekdays, location = location)

    @Test
    fun `반복 할 일은 말한 요일과 시각과 장소를 저장하고 그대로 알린다`() {
        val result = sayOne(recycling(weekdays = listOf("THURSDAY", "TUESDAY")))

        assertEquals(
            "'분리수거' 할 일을 추가했어요. 매주 화요일, 목요일 20:00에 반복하고 다음 예정일은 12월 24일이에요. 장소: 1층 수거장",
            result.text,
        )
        val saved = routines.items.single()
        assertEquals(listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY) to null, saved.weekdays to saved.cycleDays)
        assertEquals(LocalTime.of(20, 0) to "1층 수거장", saved.repeatTime to saved.location)

        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertTrue(routines.items.isEmpty())
    }

    @Test
    fun `며칠마다 하는 반복도 시각을 저장하고 말하지 않은 값은 적지 않는다`() {
        val texts =
            say(
                ActionCommand("ADD_TASK", title = "약 먹기", time = "08:30", repeatDays = 1),
                ActionCommand("ADD_TASK", title = "이불 빨래", date = "2026-12-25", time = "10:00", repeatDays = 7),
                ActionCommand("ADD_TASK", title = "화분 물 주기", weekdays = listOf("FRIDAY")),
            ).map { it.text }

        assertEquals(
            listOf(
                "'약 먹기' 할 일을 추가했어요. 매일 08:30에 반복하고 다음 예정일은 12월 24일이에요.",
                "'이불 빨래' 할 일을 추가했어요. 매주 10:00에 반복하고 다음 예정일은 12월 25일이에요.",
                "'화분 물 주기' 할 일을 추가했어요. 매주 금요일에 반복하고 다음 예정일은 12월 25일이에요.",
            ),
            texts,
        )
        assertEquals(listOf(LocalTime.of(8, 30), LocalTime.of(10, 0), null), routines.items.map { it.repeatTime })
        assertEquals(at("2026-12-25", "10:00"), routines.items[1].nextDueAt)
    }

    @Test
    fun `요일과 날짜를 함께 말하면 그날부터 처음 오는 그 요일에 시작한다`() {
        mapOf(
            "2026-12-23" to "2026-12-24",
            "2026-12-24" to "2026-12-24",
            "2026-12-25" to "2026-12-29",
            "2026-12-29" to "2026-12-29",
            "2027-01-06" to "2027-01-07",
        ).forEach { (said, first) ->
            assertEquals(ActionStatus.DONE, sayOne(recycling(date = said)).status)
            assertEquals(at(first, "20:00"), routines.items.last().nextDueAt, said)
        }
        assertEquals(ActionStatus.INVALID, sayOne(recycling(date = "2026-12-22")).status)
    }

    @Test
    fun `반복의 값이 하나라도 틀리면 저장하지 않고 INVALID다`() {
        listOf(
            recycling(weekdays = listOf("TUESDAY", "FUNDAY")),
            recycling(weekdays = listOf("화요일")),
            recycling(weekdays = listOf("")),
            ObjectMapper().findAndRegisterModules().readValue(
                """{"kind":"ADD_TASK","title":"분리수거","weekdays":["TUESDAY",null]}""",
                ActionCommand::class.java,
            ),
            recycling(repeatDays = 7),
            recycling(time = "8시"),
            recycling(time = "24:00"),
            recycling(time = "20:00:30"),
            recycling(location = "가".repeat(101)),
            ActionCommand("ADD_EVENT", title = "약속", date = "2026-12-24", time = "15:00", location = "가".repeat(101)),
        ).forEach { assertEquals(ActionStatus.INVALID, sayOne(it).status, it.toString()) }

        assertTrue(routines.items.isEmpty() && calendar.events.isEmpty())
        assertEquals(ActionStatus.DONE, sayOne(recycling(location = "가".repeat(100))).status)
    }

    @Test
    fun `반복이 아닌 할 일에 시각이나 장소가 있으면 전처럼 날짜만 저장한다`() {
        val result = sayOne(recycling(weekdays = emptyList(), date = "2026-12-24"))

        assertEquals("'분리수거' 할 일을 추가했어요. 한 번만 하고 예정일은 12월 24일이에요.", result.text)
        val saved = routines.items.single()
        assertTrue(saved.oneTime)
        assertEquals(null to null, saved.repeatTime to saved.location)
    }

    @Test
    fun `일정 추가에 장소를 말하면 저장하고 알린다`() {
        val result =
            sayOne(ActionCommand("ADD_EVENT", title = "민수 만나기", date = "2026-12-24", time = "15:00", location = " 강남역 "))

        assertEquals("'민수 만나기'(12월 24일 15:00~16:00) 일정을 추가했어요. 장소: 강남역", result.text)
        assertEquals("강남역", calendar.events.single().location)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertTrue(calendar.events.isEmpty())
    }

    @Test
    fun `반복의 시각만 바꾸면 날짜와 장소는 그대로고 되돌리면 전의 시각이다`() {
        sayOne(recycling())
        val before = routines.items.single()

        val result = sayOne(ActionCommand("UPDATE_TASK", title = "분리수거", newTime = "21:30"))

        assertEquals("'분리수거' 할 일을 고쳤어요. 바뀐 값: 반복 시각 21:30", result.text)
        assertEquals(before.copy(repeatTime = LocalTime.of(21, 30), nextDueAt = at("2026-12-24", "21:30")), routines.items.single())
        assertEquals(ActionStatus.DONE, service.undo(ME, requireNotNull(result.actionId)).status)
        assertEquals(before, routines.items.single())
    }

    @Test
    fun `한 번만 할 일에는 시각을 정하지 않지만 반복으로 바꾸면서는 정한다`() {
        routines.addOneTime("세탁소 들르기", due = "2026-12-24")
        val before = snapshot()

        listOf(
            ActionCommand("UPDATE_TASK", title = "세탁소", newTime = "20:00", newTitle = "수선집"),
            ActionCommand("UPDATE_TASK", title = "세탁소", newTime = "20:00"),
        ).forEach { assertEquals(ActionStatus.NOT_ALLOWED, sayOne(it).status) }
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_TASK", title = "세탁소", repeatDays = 7, newTime = "20:00:30")).status)
        assertEquals(before, snapshot())

        val changed = sayOne(ActionCommand("UPDATE_TASK", title = "세탁소", repeatDays = 7, newTime = "20:00"))
        assertEquals(ActionStatus.DONE, changed.status)
        assertEquals(LocalTime.of(20, 0), routines.items.single().repeatTime)
        assertEquals(ActionStatus.DONE, service.undo(ME, requireNotNull(changed.actionId)).status)
        assertEquals(before, snapshot())
    }

    // 말로 바꾸는 반복 요일 (#323)

    private fun toWeekdays(
        vararg weekdays: String,
        title: String = "분리수거",
        newTitle: String? = null,
        newTime: String? = null,
        repeatDays: Int? = null,
    ) = ActionCommand(
        "UPDATE_TASK",
        title,
        newTitle = newTitle,
        newTime = newTime,
        repeatDays = repeatDays,
        weekdays = weekdays.toList(),
    )

    @Test
    fun `반복 요일을 바꾸면 시각과 장소는 그대로고 새 요일과 다음 예정일을 알리고 되돌린다`() {
        sayOne(recycling())
        val before = routines.items.single()

        val result = sayOne(toWeekdays("SATURDAY", "WEDNESDAY"))

        assertEquals("'분리수거' 할 일을 고쳤어요. 바뀐 값: 매주 수요일, 토요일 반복, 다음 예정일 12월 23일", result.text)
        assertEquals(
            before.copy(weekdays = listOf(DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY), nextDueAt = at("2026-12-23", "20:00")),
            routines.items.single(),
        )
        assertEquals(ActionStatus.DONE, service.undo(ME, requireNotNull(result.actionId)).status)
        assertEquals(before, routines.items.single())
    }

    @Test
    fun `며칠마다 하던 일과 한 번만 할 일은 요일 반복이 되고 되돌리면 전의 반복이다`() {
        routines.add("빨래", due = "2026-12-28")
        routines.items[0] = routines.items[0].copy(repeatTime = LocalTime.of(20, 0), location = "지하 세탁실")
        routines.addOneTime("세탁소 들르기", due = "2026-12-24")
        val before = snapshot()

        listOf("빨래" to "20:00", "세탁소 들르기" to "18:00").forEach { (title, time) ->
            val result = sayOne(toWeekdays("SATURDAY", title = title))

            assertEquals("'$title' 할 일을 고쳤어요. 바뀐 값: 매주 토요일 반복, 다음 예정일 12월 26일", result.text)
            val changed = routines.items.single { it.name == title }
            assertEquals(listOf(DayOfWeek.SATURDAY) to null, changed.weekdays to changed.cycleDays)
            assertEquals(at("2026-12-26", time) to false, changed.nextDueAt to changed.oneTime)

            assertEquals(ActionStatus.DONE, service.undo(ME, requireNotNull(result.actionId)).status)
            assertEquals(before, snapshot())
        }
    }

    @Test
    fun `요일과 함께 말한 시각과 이름도 바꾸고 한 번만 할 일도 요일을 말하면 시각을 정한다`() {
        sayOne(recycling())
        routines.addOneTime("세탁소 들르기", due = "2026-12-24")
        val before = snapshot()

        val changed = sayOne(toWeekdays("FRIDAY", newTitle = "재활용", newTime = "21:30"))
        val repeated = sayOne(toWeekdays("FRIDAY", title = "세탁소", newTime = "10:00"))

        assertEquals("'분리수거' 할 일을 고쳤어요. 바뀐 값: 이름 '재활용', 매주 금요일 반복, 반복 시각 21:30, 다음 예정일 12월 25일", changed.text)
        assertEquals(ActionStatus.DONE, repeated.status)
        assertEquals(listOf(at("2026-12-25", "21:30"), at("2026-12-25", "10:00")), routines.items.map { it.nextDueAt })
        assertEquals(listOf("1층 수거장", null), routines.items.map { it.location })

        listOf(repeated, changed).forEach { assertEquals(ActionStatus.DONE, service.undo(ME, requireNotNull(it.actionId)).status) }
        assertEquals(before, snapshot())
    }

    @Test
    fun `바꿀 요일이 틀리거나 며칠마다와 함께 오면 INVALID이고 함께 말한 값도 바꾸지 않는다`() {
        sayOne(recycling())
        val before = snapshot()

        listOf(
            toWeekdays("FRIDAY", "FUNDAY", newTitle = "재활용"),
            toWeekdays("금요일", newTime = "21:00"),
            toWeekdays("FRIDAY", newTime = "21:00:30"),
            toWeekdays("FRIDAY", repeatDays = 7),
            toWeekdays(),
        ).forEach { assertEquals(ActionStatus.INVALID, sayOne(it).status, it.toString()) }

        assertEquals(before, snapshot())
    }

    @Test
    fun `다른 회원은 요일을 바꾸거나 되돌리지 못하고 캘린더 동의가 없어도 내 요일은 바꾸고 되돌린다`() {
        sayOne(recycling())
        val before = snapshot()
        calendar.integrated = false

        assertEquals(ActionStatus.NOT_FOUND, say(toWeekdays("FRIDAY"), memberId = OTHER).single().status)
        assertEquals(before, snapshot())

        val changed = requireNotNull(sayOne(toWeekdays("FRIDAY")).actionId)
        val after = snapshot()
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.undo(OTHER, changed) }.status)
        assertEquals(after, snapshot())
        assertEquals(ActionStatus.DONE, service.undo(ME, changed).status)
        assertEquals(before, snapshot())
    }

    @Test
    fun `시각만 바꾸라고 하면 일정과 반복 중 실제로 있는 쪽을 바꾼다`() {
        sayOne(recycling())
        routines.addOneTime("택배 부치기", due = "2026-12-24")
        calendar.add("치과", "2026-12-24", "15:00")

        val task = sayOne(ActionCommand("UPDATE_EVENT", title = "분리수거", newTime = "21:00"))
        val event = sayOne(ActionCommand("UPDATE_TASK", title = "치과", newTime = "16:00"))

        assertEquals(
            listOf("UPDATE_TASK" to ActionStatus.DONE, "UPDATE_EVENT" to ActionStatus.DONE),
            listOf(task, event).map {
                it.kind to
                    it.status
            },
        )
        assertEquals(LocalTime.of(21, 0) to "16:00", routines.items.first().repeatTime to calendar.events.single().startTime())
        // 하루만 바꾸라는 말일 수 있으면 모든 날의 시각을 바꾸지 않는다.
        listOf(
            ActionCommand("UPDATE_EVENT", title = "분리수거", date = "2026-12-24", newTime = "22:00"),
            ActionCommand("UPDATE_EVENT", title = "택배", newTime = "22:00"),
        ).forEach { assertEquals(ActionStatus.NOT_FOUND, sayOne(it).status) }

        calendar.add("분리수거", "2026-12-26", "10:00")
        assertEquals("UPDATE_EVENT", sayOne(ActionCommand("UPDATE_EVENT", title = "분리수거", newTime = "11:00")).kind)
        assertEquals("UPDATE_TASK", sayOne(ActionCommand("UPDATE_TASK", title = "분리수거", newTime = "22:00")).kind)
    }

    @Test
    fun `반복의 시각과 장소도 다른 회원은 바꾸거나 되돌리지 못하고 캘린더 동의와는 상관없다`() {
        val added = requireNotNull(sayOne(recycling()).actionId)
        calendar.add("치과", "2026-12-24", "15:00")
        val before = snapshot()

        listOf("UPDATE_TASK", "UPDATE_EVENT").forEach { kind ->
            val result = say(ActionCommand(kind, title = "분리수거", newTime = "21:00"), memberId = OTHER).single()
            assertEquals(ActionStatus.NOT_FOUND, result.status)
        }
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.undo(OTHER, added) }.status)
        calendar.integrated = false
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("UPDATE_TASK", title = "치과", newTime = "16:00")).status)
        assertEquals(before, snapshot())

        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UPDATE_TASK", title = "분리수거", newTime = "21:00")).status)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertEquals(before, snapshot())
    }

    @Test
    fun `새 값이 없던 때의 기록도 읽어서 되돌린다`() {
        val mapper = ObjectMapper().findAndRegisterModules()
        routines.add("빨래", due = "2026-12-23")
        val before = snapshot()
        val id = requireNotNull(sayOne(ActionCommand("UPDATE_TASK", title = "빨래", newTitle = "이불 빨래")).actionId)
        val action = requireNotNull(actions.findByIdAndMemberId(id, ME))
        val old = mapper.valueToTree<ObjectNode>(action.detail)
        (old["command"] as ObjectNode).remove(listOf("weekdays", "location"))
        old["steps"].forEach { step ->
            listOf("before", "after").forEach { (step[it] as ObjectNode).remove(listOf("taskRepeatTime", "taskLocation")) }
        }
        action.detail = mapper.treeToValue(old, ActionDetail::class.java)

        assertEquals(ActionStatus.DONE, service.undo(ME, id).status)
        assertEquals(before, snapshot())
    }

    // 대상 찾기

    @Test
    fun `이름이 맞는 일정이 둘이면 고르지 않고 후보를 준다`() {
        calendar.add("치과", "2026-12-24", "15:00")
        calendar.add("치과", "2026-12-30", "10:00")

        val result = sayOne(ActionCommand("UPDATE_EVENT", title = "치과", newTime = "16:00"))

        assertEquals(ActionStatus.AMBIGUOUS, result.status)
        assertEquals(listOf("치과 (12월 24일 15:00)", "치과 (12월 30일 10:00)"), result.candidates)
        assertNull(result.actionId)
        assertEquals("15:00", calendar.events.first().startTime())
    }

    @Test
    fun `날짜와 시각을 함께 보아 하나로 좁힌다`() {
        calendar.add("치과", "2026-12-24", "15:00")
        calendar.add("치과", "2026-12-30", "10:00")
        calendar.add("치과", "2026-12-30", "17:00")

        assertEquals(
            ActionStatus.AMBIGUOUS,
            sayOne(ActionCommand("UPDATE_EVENT", title = "치과", date = "2026-12-30", newTime = "11:00")).status,
        )
        val result = sayOne(ActionCommand("UPDATE_EVENT", title = "치과", date = "2026-12-30", time = "17:00", newTime = "18:00"))

        assertEquals(ActionStatus.DONE, result.status)
        assertEquals(listOf("15:00", "10:00", "18:00"), calendar.events.map { it.startTime() })
    }

    @Test
    fun `말한 날짜에 없으면 다른 날 일정을 고르지 않는다`() {
        calendar.add("치과", "2026-12-26", "15:00")

        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("DELETE_EVENT", title = "치과", date = "2026-12-24")).status)
    }

    @Test
    fun `날짜를 말하지 않으면 지난 일정은 보지 않는다`() {
        calendar.add("치과", "2026-12-20", "15:00")
        calendar.add("치과", "2026-12-26", "15:00")

        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UPDATE_EVENT", title = "치과", newDate = "2026-12-27")).status)
        assertEquals(listOf("2026-12-20", "2026-12-27"), calendar.events.map { it.startDate() })
    }

    @Test
    fun `후보는 다섯 개까지만 준다`() {
        repeat(7) { shopping.add("우유 $it") }

        assertEquals(5, sayOne(ActionCommand("CHECK_SHOPPING", title = "우유")).candidates.size)
    }

    @Test
    fun `이름도 날짜도 없으면 INVALID다`() {
        shopping.add("우유")
        calendar.add("치과", "2026-12-24", "15:00")

        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("CHECK_SHOPPING")).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("DELETE_EVENT")).status)
        assertEquals(ActionStatus.NEEDS_CONFIRM, sayOne(ActionCommand("DELETE_EVENT", date = "2026-12-24")).status)
    }

    @Test
    fun `이미 산 장보기 항목은 찾지 않는다`() {
        shopping.add("우유", checked = true)

        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("CHECK_SHOPPING", title = "우유")).status)
    }

    // 고치기

    @Test
    fun `일정을 옮기면 길이와 장소가 남는다`() {
        calendar.add("치과", "2026-12-24", "15:00", minutes = 90, location = "강남")

        val result = sayOne(ActionCommand("UPDATE_EVENT", title = "치과", newDate = "2026-12-25", newTitle = "치과 검진"))

        assertEquals("'치과'(12월 24일 15:00~16:30) 일정을 '치과 검진'(12월 25일 15:00~16:30)으로 바꿨어요.", result.text)
        assertEquals("강남", calendar.events.single().location)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_EVENT", title = "치과 검진")).status)
    }

    @Test
    fun `휴대폰에서 온 일정은 고치거나 지우지 않고 이유를 준다`() {
        calendar.add("회의", "2026-12-24", "15:00", externalId = "device-1")

        listOf(
            ActionCommand("UPDATE_EVENT", title = "회의", newTime = "16:00"),
            ActionCommand("DELETE_EVENT", title = "회의"),
        ).forEach {
            val result = sayOne(it)
            assertEquals(ActionStatus.NOT_ALLOWED, result.status)
            assertTrue("휴대폰" in result.text)
        }
        assertEquals("15:00", calendar.events.single().startTime())
    }

    @Test
    fun `할 일 미루기는 새 날짜가 예정일이 되고 앞당기지 못한다`() {
        routines.add("빨래", due = "2026-12-23")

        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("POSTPONE_TASK", title = "빨래")).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("POSTPONE_TASK", title = "빨래", newDate = "2026-12-23")).status)
        val result = sayOne(ActionCommand("POSTPONE_TASK", title = "빨래", newDate = "2026-12-25"))

        assertEquals("'빨래' 할 일을 12월 25일로 미뤘어요.", result.text)
        assertEquals(LocalDate.of(2026, 12, 25), routines.items.single().dueOn())
    }

    @Test
    fun `할 일과 장보기와 집에 있는 것은 말한 값만 고치고 무엇이 바뀌었는지 알린다`() {
        routines.add("빨래", due = "2026-12-23")
        shopping.add("우유", quantity = "2개")
        shopping.addOwned("두부", quantity = "반 모")

        val results =
            say(
                ActionCommand("UPDATE_TASK", title = "빨래", repeatDays = 3),
                ActionCommand("UPDATE_SHOPPING", title = "우유", newTitle = "두유"),
                ActionCommand("UPDATE_PANTRY", title = "두부", quantity = "한 모"),
            )

        assertEquals(
            listOf(
                "'빨래' 할 일을 고쳤어요. 바뀐 값: 3일마다 반복, 다음 예정일 12월 19일",
                "장보기에서 '우유'를 고쳤어요. 바뀐 값: 이름 '두유'",
                "집에 있는 물건에서 '두부'를 고쳤어요. 바뀐 값: 수량 한 모",
            ),
            results.map { it.text },
        )
        assertEquals("두유" to "2개", shopping.items.single().let { it.name to it.quantity })
        assertEquals("두부" to "한 모", shopping.owned.single().let { it.name to it.quantity })
    }

    @Test
    fun `고칠 값이 없거나 틀리거나 하나로 좁히지 못하면 고치지 않고 다른 회원의 것은 찾지 않는다`() {
        routines.add("이불 빨래", due = "2026-12-23")
        routines.add("수건 빨래", due = "2026-12-23")
        shopping.add("우유")
        shopping.addOwned("두부")
        val before = snapshot()

        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_TASK", title = "이불 빨래")).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_TASK", title = "이불 빨래", repeatDays = 0)).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_TASK", all = true, repeatDays = 3)).status)
        assertEquals(ActionStatus.AMBIGUOUS, sayOne(ActionCommand("UPDATE_TASK", title = "빨래", repeatDays = 3, all = true)).status)
        listOf("UPDATE_SHOPPING" to "우유", "UPDATE_PANTRY" to "두부").forEach { (kind, title) ->
            assertEquals(ActionStatus.INVALID, sayOne(ActionCommand(kind, title = title)).status)
            assertEquals(ActionStatus.INVALID, sayOne(ActionCommand(kind, title = title, quantity = "가".repeat(51))).status)
            assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand(kind, title = title, quantity = "1개"), memberId = OTHER).single().status)
        }
        assertEquals(before, snapshot())
    }

    // 일정과 할 일 가려내기 (#283)

    @Test
    fun `미루라는 말에 맞는 할 일이 없고 일정이 있으면 일정을 옮긴다`() {
        routines.add("빨래", due = "2026-12-23")
        calendar.add("요가", "2026-12-24", "19:00")

        val result = sayOne(ActionCommand("POSTPONE_TASK", title = "요가", date = "2026-12-24", newDate = "2026-12-26"))

        assertEquals("UPDATE_EVENT", result.kind)
        assertEquals("'요가'(12월 24일 19:00~20:00) 일정을 '요가'(12월 26일 19:00~20:00)으로 바꿨어요.", result.text)
        assertEquals("2026-12-26", calendar.events.single().startDate())
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertEquals("2026-12-24", calendar.events.single().startDate())
    }

    @Test
    fun `미루라는 말에 새 시각이 있으면 이름이 같은 할 일이 있어도 일정을 옮긴다`() {
        routines.add("저녁 모임", due = "2026-12-25")
        calendar.add("저녁 모임", "2026-12-25", "19:00")

        val result = sayOne(ActionCommand("POSTPONE_TASK", title = "저녁 모임", date = "2026-12-25", newTime = "21:00"))

        assertEquals("UPDATE_EVENT" to ActionStatus.DONE, result.kind to result.status)
        assertEquals("21:00", calendar.events.single().startTime())
        assertEquals(LocalDate.of(2026, 12, 25), routines.items.single().dueOn())
    }

    @Test
    fun `새 시각을 말해도 맞는 일정이 없으면 할 일을 날짜만 미룬다`() {
        routines.add("빨래", due = "2026-12-23")

        val result = sayOne(ActionCommand("POSTPONE_TASK", title = "빨래", newDate = "2026-12-25", newTime = "09:00"))

        assertEquals("'빨래' 할 일을 12월 25일로 미뤘어요.", result.text)
        assertEquals("POSTPONE_TASK", result.kind)
    }

    @Test
    fun `날짜만 바꾸라는 일정이 없고 할 일이 있으면 할 일을 미룬다`() {
        routines.add("빨래", due = "2026-12-23")

        val result = sayOne(ActionCommand("UPDATE_EVENT", title = "빨래", date = "2026-12-23", newDate = "2026-12-25"))

        assertEquals("POSTPONE_TASK", result.kind)
        assertEquals("'빨래' 할 일을 12월 25일로 미뤘어요.", result.text)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertEquals(LocalDate.of(2026, 12, 23), routines.items.single().dueOn())
    }

    @Test
    fun `일정의 시각이나 이름을 말했거나 예정일이 말한 날짜와 다르면 할 일로 보지 않는다`() {
        routines.add("빨래", due = "2026-12-23")

        listOf(
            ActionCommand("UPDATE_EVENT", title = "빨래", newDate = "2026-12-25", newTime = "09:00"),
            ActionCommand("UPDATE_EVENT", title = "빨래", newDate = "2026-12-25", endTime = "09:00"),
            ActionCommand("UPDATE_EVENT", title = "빨래", newDate = "2026-12-25", newTitle = "청소"),
            ActionCommand("UPDATE_EVENT", title = "빨래", newDate = "2026-12-25", time = "09:00"),
            ActionCommand("UPDATE_EVENT", title = "빨래", date = "2026-12-24", newDate = "2026-12-25"),
        ).forEach { assertEquals(ActionStatus.NOT_FOUND, sayOne(it).status, it.toString()) }
        assertEquals(LocalDate.of(2026, 12, 23), routines.items.single().dueOn())
    }

    @Test
    fun `일정과 할 일에 다 있으면 고르지 않고 후보를 준다`() {
        routines.add("요가", due = "2026-12-23")
        calendar.add("요가", "2026-12-24", "19:00")

        listOf("POSTPONE_TASK", "UPDATE_EVENT").forEach { kind ->
            val result = sayOne(ActionCommand(kind, title = "요가", newDate = "2026-12-26"))

            assertEquals(kind to ActionStatus.AMBIGUOUS, result.kind to result.status)
            assertEquals("'요가' 할 일과 일정이 모두 있어요. 어느 것인지 알려 주세요.", result.text)
            assertEquals(listOf("요가 (할 일 12월 23일)", "요가 (12월 24일 19:00)"), result.candidates)
        }
        assertEquals("2026-12-24", calendar.events.single().startDate())
        assertEquals(LocalDate.of(2026, 12, 23), routines.items.single().dueOn())
    }

    @Test
    fun `일정과 할 일에 다 있어도 말한 날짜가 하나에만 맞으면 그것이다`() {
        routines.add("요가", due = "2026-12-23")
        calendar.add("요가", "2026-12-24", "19:00")

        val event = sayOne(ActionCommand("POSTPONE_TASK", title = "요가", date = "2026-12-24", newDate = "2026-12-26"))
        val task = sayOne(ActionCommand("UPDATE_EVENT", title = "요가", date = "2026-12-23", newDate = "2026-12-27"))

        assertEquals(listOf("UPDATE_EVENT", "POSTPONE_TASK"), listOf(event.kind, task.kind))
        assertEquals("2026-12-26", calendar.events.single().startDate())
        assertEquals(LocalDate.of(2026, 12, 27), routines.items.single().dueOn())
    }

    @Test
    fun `시킨 종류에만 이름이 똑같은 것이 있으면 묻지 않는다`() {
        routines.add("빨래", due = "2026-12-23")
        calendar.add("빨래방 예약", "2026-12-24", "19:00")
        calendar.add("치과", "2026-12-24", "15:00")
        routines.add("치과 예약하기", due = "2026-12-23")

        val task = sayOne(ActionCommand("POSTPONE_TASK", title = "빨래", newDate = "2026-12-26"))
        val event = sayOne(ActionCommand("UPDATE_EVENT", title = "치과", newDate = "2026-12-26"))
        val unsure = sayOne(ActionCommand("POSTPONE_TASK", title = "치과", newDate = "2026-12-27"))

        assertEquals(listOf("POSTPONE_TASK", "UPDATE_EVENT"), listOf(task, event).filter { it.status == ActionStatus.DONE }.map { it.kind })
        assertEquals(ActionStatus.AMBIGUOUS, unsure.status)
    }

    @Test
    fun `일정으로 바꿔 다룰 때도 휴대폰 일정은 막고 여러 개면 확인한다`() {
        calendar.add("회의", "2026-12-24", "15:00", externalId = "device-1")
        calendar.add("요가", "2026-12-24", "19:00")
        calendar.add("요가", "2026-12-25", "19:00")

        val device = sayOne(ActionCommand("POSTPONE_TASK", title = "회의", newTime = "16:00"))
        assertEquals(ActionStatus.NOT_ALLOWED, device.status)
        assertTrue("휴대폰" in device.text)
        assertEquals(ActionStatus.AMBIGUOUS, sayOne(ActionCommand("POSTPONE_TASK", title = "요가", newTime = "20:00")).status)

        val asked = sayOne(ActionCommand("POSTPONE_TASK", title = "요가", newTime = "20:00", all = true))
        assertEquals("UPDATE_EVENT" to ActionStatus.NEEDS_CONFIRM, asked.kind to asked.status)
        assertEquals(listOf("15:00", "19:00", "19:00"), calendar.events.map { it.startTime() })
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("CONFIRM")).status)
        assertEquals(listOf("15:00", "20:00", "20:00"), calendar.events.map { it.startTime() })
    }

    @Test
    fun `캘린더 동의가 없으면 일정을 보지 않고 할 일만 미룬다`() {
        calendar.add("요가", "2026-12-24", "19:00")
        routines.add("빨래", due = "2026-12-23")
        val asked = requireNotNull(sayOne(ActionCommand("POSTPONE_TASK", title = "요가", newTime = "20:00")).actionId)
        calendar.integrated = false

        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, asked).status)
        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ActionCommand("POSTPONE_TASK", title = "요가", newTime = "21:00")).status)
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("POSTPONE_TASK", title = "요가", newDate = "2026-12-26")).status)
        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ActionCommand("UPDATE_EVENT", title = "요가", newDate = "2026-12-26")).status)
        assertEquals("20:00", calendar.events.single().startTime())
        assertEquals("POSTPONE_TASK", sayOne(ActionCommand("UPDATE_EVENT", title = "빨래", newDate = "2026-12-25")).kind)
    }

    @Test
    fun `지우기는 종류를 바꾸지 않고 다른 회원의 일정과 할 일은 찾지 않는다`() {
        calendar.add("요가", "2026-12-24", "19:00")
        routines.add("빨래", due = "2026-12-23")

        listOf(
            ActionCommand("DELETE_TASK", title = "요가"),
            ActionCommand("DELETE_EVENT", title = "빨래"),
        ).forEach { assertEquals(ActionStatus.NOT_FOUND, sayOne(it).status) }
        listOf(
            ActionCommand("POSTPONE_TASK", title = "요가", newTime = "20:00"),
            ActionCommand("UPDATE_EVENT", title = "빨래", newDate = "2026-12-25"),
        ).forEach { assertEquals(ActionStatus.NOT_FOUND, say(it, memberId = OTHER).single().status) }
    }

    // 일정 완료

    @Test
    fun `다 했다는 할 일이 없으면 휴대폰 일정이라도 일정을 완료하고 되돌린다`() {
        calendar.add("치과", "2026-12-23", "08:00", externalId = "device-1")

        val result = sayOne(ActionCommand("COMPLETE_TASK", title = "치과"))

        assertEquals("COMPLETE_TASK" to ActionStatus.DONE, result.kind to result.status)
        assertEquals("'치과'(12월 23일 08:00~09:00) 일정을 완료한 것으로 표시했어요.", result.text)
        assertTrue(result.undoable)
        assertEquals(now, calendar.events.single().completedAt)
        assertEquals(
            "COMPLETE_TASK",
            service
                .refresh(ME, listOf(listOf(result)))
                .single()
                .single()
                .kind,
        )
        // 이미 완료한 일정은 다시 찾지 않는다.
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("COMPLETE_TASK", title = "치과")).status)

        val undone = service.undo(ME, requireNotNull(result.actionId))

        assertEquals("'치과'(12월 23일 08:00~09:00) 일정 완료 표시를 되돌렸어요.", undone.text)
        assertNull(calendar.events.single().completedAt)
    }

    @Test
    fun `할 일과 일정에 모두 있으면 할 일을 완료한다`() {
        routines.add("요가", due = "2026-12-23")
        calendar.add("요가", "2026-12-23", "19:00")

        assertEquals("'요가' 할 일을 오늘 한 것으로 표시했어요.", sayOne(ActionCommand("COMPLETE_TASK", title = "요가")).text)
        assertNull(calendar.events.single().completedAt)
    }

    @Test
    fun `앞날의 일정과 오래된 일정은 완료하지 않는다`() {
        calendar.add("등산", "2026-12-24", "09:00")
        calendar.add("등산", "2026-12-19", "09:00")
        calendar.add("등산", "2026-12-26", "09:00")

        listOf(null, "2026-12-23", "2026-12-26").forEach {
            assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("COMPLETE_TASK", title = "등산", date = it)).status)
        }
        assertTrue(calendar.events.all { it.completedAt == null })
        // 날짜를 말했으면 오래된 것도 그날의 일정을 찾는다.
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("COMPLETE_TASK", title = "등산", date = "2026-12-19")).status)
        assertEquals(listOf("2026-12-19"), calendar.events.filter { it.completedAt != null }.map { it.startDate() })
    }

    @Test
    fun `이름이 같은 일정이 여럿이면 오늘 것을 먼저 보고 그래도 여럿이면 묻는다`() {
        calendar.add("회의", "2026-12-22", "10:00")
        calendar.add("회의", "2026-12-23", "10:00")
        calendar.add("산책", "2026-12-21", "10:00")
        calendar.add("산책", "2026-12-22", "10:00")
        calendar.add("제주 여행", "2026-12-15", "10:00", minutes = 8 * 24 * 60)

        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("COMPLETE_TASK", title = "회의")).status)
        assertEquals(listOf("2026-12-23"), calendar.events.filter { it.completedAt != null }.map { it.startDate() })
        assertEquals(
            listOf("산책 (12월 21일 10:00)", "산책 (12월 22일 10:00)"),
            sayOne(ActionCommand("COMPLETE_TASK", title = "산책")).candidates,
        )
        // 먼저 시작했어도 오늘까지 이어진 여행은 오늘 일정이다.
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("COMPLETE_TASK", title = "여행", date = "2026-12-23")).status)

        val asked = sayOne(ActionCommand("COMPLETE_TASK", title = "산책", all = true))
        assertEquals("COMPLETE_TASK" to ActionStatus.NEEDS_CONFIRM, asked.kind to asked.status)
        assertTrue(asked.text.endsWith("일정을 완료한 것으로 표시할까요?"))
        val confirmed = sayOne(ActionCommand("CONFIRM"))
        assertTrue(calendar.events.filter { it.title == "산책" }.all { it.completedAt != null })
        assertEquals(ActionStatus.DONE, service.undo(ME, requireNotNull(confirmed.actionId)).status)
        assertTrue(calendar.events.filter { it.title == "산책" }.all { it.completedAt == null })
    }

    @Test
    fun `일정 완료도 동의가 없으면 하지 않고 다른 회원은 찾지 못하며 새 kind는 받지 않는다`() {
        calendar.add("치과", "2026-12-23", "08:00")
        val command = ActionCommand("COMPLETE_TASK", title = "치과")

        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("COMPLETE_EVENT", title = "치과")).status)
        assertEquals(ActionStatus.NOT_FOUND, say(command, memberId = OTHER).single().status)
        val done = requireNotNull(sayOne(command).actionId)
        calendar.integrated = false
        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, done).status)
        calendar.events[0] = calendar.events[0].copy(completedAt = null)
        assertEquals("'치과' 할 일을 찾지 못했어요.", sayOne(command).text)
        assertNull(calendar.events.single().completedAt)
    }

    @Test
    fun `완료한 일정을 옮기거나 지웠다가 되돌리면 완료도 돌아온다`() {
        calendar.add("치과", "2026-12-23", "08:00")
        sayOne(ActionCommand("COMPLETE_TASK", title = "치과"))
        val completedAt = requireNotNull(calendar.events.single().completedAt)

        val moved = sayOne(ActionCommand("UPDATE_EVENT", title = "치과", newDate = "2026-12-26"))
        assertNull(calendar.events.single().completedAt)
        assertEquals(ActionStatus.DONE, service.undo(ME, requireNotNull(moved.actionId)).status)
        assertEquals(completedAt, calendar.events.single().completedAt)

        val asked = sayOne(ActionCommand("DELETE_EVENT", title = "치과"))
        service.confirm(ME, requireNotNull(asked.actionId))
        assertEquals(ActionStatus.DONE, service.undo(ME, asked.actionId).status)
        assertEquals(completedAt, calendar.events.single().completedAt)
    }

    // 확인

    @Test
    fun `지우기는 먼저 묻고 확인하면 지운다`() {
        calendar.add("치과", "2026-12-24", "15:00")

        val asked = sayOne(ActionCommand("DELETE_EVENT", title = "치과"))
        assertEquals(ActionStatus.NEEDS_CONFIRM, asked.status)
        assertFalse(asked.undoable)
        assertEquals(1, calendar.events.size)

        val confirmed = sayOne(ActionCommand("CONFIRM"))
        assertEquals(ActionStatus.DONE, confirmed.status)
        assertEquals("CONFIRM", confirmed.kind)
        assertEquals(asked.actionId, confirmed.actionId)
        assertTrue(calendar.events.isEmpty())
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("CONFIRM")).status)
    }

    @Test
    fun `같은 요청 안의 CONFIRM으로는 확인되지 않는다`() {
        calendar.add("치과", "2026-12-24", "15:00")

        val results = say(ActionCommand("DELETE_EVENT", title = "치과"), ActionCommand("CONFIRM"))

        assertEquals(listOf(ActionStatus.NEEDS_CONFIRM, ActionStatus.NOT_FOUND), results.map { it.status })
        assertEquals(1, calendar.events.size)
    }

    @Test
    fun `여러 개를 바꾸는 것은 먼저 묻고 하나뿐이면 바로 한다`() {
        shopping.add("우유")
        shopping.add("두부")

        assertEquals(ActionStatus.NEEDS_CONFIRM, sayOne(ActionCommand("CHECK_SHOPPING", all = true)).status)
        assertTrue(shopping.items.none { it.checked })
        say(ActionCommand("CONFIRM"))
        assertTrue(shopping.items.all { it.checked })

        shopping.add("휴지")
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("CHECK_SHOPPING", all = true)).status)
    }

    @Test
    fun `할 일을 다 했다고 하면 오늘까지인 것만 고른다`() {
        routines.add("빨래", due = "2026-12-22")
        routines.add("청소", due = "2026-12-23")
        routines.add("이불 빨래", due = "2026-12-30")

        val result = sayOne(ActionCommand("COMPLETE_TASK", all = true))

        assertEquals("'빨래', '청소' 할 일을 오늘 한 것으로 표시할까요?", result.text)
    }

    @Test
    fun `한 요청에서 물어본 것은 함께 확인한다`() {
        shopping.add("우유")
        calendar.add("치과", "2026-12-24", "15:00")
        val asked = say(ActionCommand("DELETE_SHOPPING", title = "우유"), ActionCommand("DELETE_EVENT", title = "치과"))
        assertEquals(2, asked.map { it.actionId }.distinct().size)

        val confirmed = say(ActionCommand("CONFIRM"))

        assertEquals(listOf(ActionStatus.DONE, ActionStatus.DONE), confirmed.map { it.status })
        assertTrue(shopping.items.isEmpty() && calendar.events.isEmpty())
    }

    @Test
    fun `물어본 뒤 대상이 바뀌거나 없어졌으면 하지 않는다`() {
        calendar.add("치과", "2026-12-24", "15:00")
        sayOne(ActionCommand("DELETE_EVENT", title = "치과"))
        calendar.events[0] = calendar.events[0].copy(startAt = Instant.parse("2026-12-24T01:00:00Z"))

        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ActionCommand("CONFIRM")).status)
        assertEquals(1, calendar.events.size)
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("CONFIRM")).status)

        val asked = sayOne(ActionCommand("DELETE_EVENT", title = "치과"))
        calendar.events.clear()
        assertEquals(ActionStatus.NOT_ALLOWED, service.confirm(ME, requireNotNull(asked.actionId)).status)
    }

    @Test
    fun `10분이 지난 확인은 버린다`() {
        shopping.add("우유")
        val asked = sayOne(ActionCommand("DELETE_SHOPPING", title = "우유"))
        now += Duration.ofMinutes(10)

        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("CONFIRM")).status)
        assertNotEquals(ActionStatus.DONE, service.confirm(ME, requireNotNull(asked.actionId)).status)
        assertEquals(1, shopping.items.size)
    }

    @Test
    fun `새 명령이 오면 실패하더라도 앞의 확인 대기를 취소한다`() {
        shopping.add("우유")
        val first = sayOne(ActionCommand("DELETE_SHOPPING", title = "우유"))
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("CHECK_SHOPPING", title = "없는 것")).status)

        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("CONFIRM")).status)
        assertEquals(ActionStatus.NOT_ALLOWED, service.confirm(ME, requireNotNull(first.actionId)).status)
        assertEquals(1, shopping.items.size)
    }

    @Test
    fun `확인과 새 명령을 함께 말하면 순서와 상관없이 둘 다 한다`() {
        shopping.add("우유")
        sayOne(ActionCommand("DELETE_SHOPPING", title = "우유"))

        val results = say(ActionCommand("ADD_SHOPPING", title = "두부"), ActionCommand("CONFIRM"))

        assertEquals(listOf(ActionStatus.DONE, ActionStatus.DONE), results.map { it.status })
        assertEquals(listOf("두부"), shopping.items.map { it.name })
    }

    @Test
    fun `취소하면 하지 않는다`() {
        shopping.add("우유")
        val asked = sayOne(ActionCommand("DELETE_SHOPPING", title = "우유"))

        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("CANCEL")).status)
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("CANCEL")).status)
        assertEquals(ActionStatus.NOT_ALLOWED, service.confirm(ME, requireNotNull(asked.actionId)).status)
        assertEquals(1, shopping.items.size)
    }

    @Test
    fun `앱에서 확인을 두 번 눌러도 한 번만 하고 같은 결과를 준다`() {
        shopping.add("우유")
        shopping.add("두부")
        val id = requireNotNull(sayOne(ActionCommand("DELETE_SHOPPING", title = "우유")).actionId)

        val first = service.confirm(ME, id)

        assertEquals(ActionStatus.DONE, first.status)
        assertEquals(first, service.confirm(ME, id))
        assertEquals(listOf("두부"), shopping.items.map { it.name })
    }

    // 되돌리기

    @Test
    fun `되돌리기는 가장 최근 요청에 한 번만 된다`() {
        sayOne(ActionCommand("ADD_SHOPPING", title = "우유"))
        say(ActionCommand("ADD_SHOPPING", title = "두부"), ActionCommand("ADD_SHOPPING", title = "대파"))

        assertEquals(listOf(ActionStatus.DONE, ActionStatus.DONE), say(ActionCommand("UNDO")).map { it.status })
        assertEquals(listOf("우유"), shopping.items.map { it.name })
        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ActionCommand("UNDO")).status)
        assertEquals(listOf("우유"), shopping.items.map { it.name })
    }

    @Test
    fun `확인해서 한 일만 되돌리고 그전에 함께 말한 일은 두지 않는다`() {
        shopping.add("우유")
        say(ActionCommand("ADD_SHOPPING", title = "두부"), ActionCommand("DELETE_SHOPPING", title = "우유"))
        say(ActionCommand("CONFIRM"))

        assertEquals("'우유' 장보기 항목 삭제를 되돌렸어요.", say(ActionCommand("UNDO")).single().text)
        assertEquals(setOf("우유", "두부"), shopping.items.map { it.name }.toSet())
    }

    @Test
    fun `되돌릴 일이 없으면 NOT_FOUND다`() {
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("UNDO")).status)
    }

    @Test
    fun `모든 종류를 원래 값으로 되돌린다`() {
        calendar.add("치과", "2026-12-24", "15:00", location = "강남")
        routines.add("빨래", due = "2026-12-23")
        routines.items[0] = routines.items[0].copy(repeatTime = LocalTime.of(20, 0), location = "지하 세탁실")
        routines.addOneTime("세탁소 들르기", due = "2026-12-24")
        shopping.add("우유", quantity = "2개")
        shopping.addOwned("두부", quantity = "반 모")
        val before = snapshot()

        listOf(
            ActionCommand("ADD_EVENT", title = "미용실", date = "2026-12-26", time = "11:00"),
            ActionCommand("UPDATE_EVENT", title = "치과", newDate = "2026-12-25", newTitle = "검진"),
            ActionCommand("DELETE_EVENT", title = "치과"),
            ActionCommand("ADD_TASK", title = "청소"),
            ActionCommand("ADD_TASK", title = "화분 물 주기", repeatDays = 3),
            ActionCommand("COMPLETE_TASK", title = "세탁소 들르기"),
            ActionCommand("POSTPONE_TASK", title = "세탁소 들르기", newDate = "2026-12-28"),
            ActionCommand("DELETE_TASK", title = "세탁소 들르기"),
            ActionCommand("COMPLETE_TASK", all = true, date = "2026-12-24"),
            ActionCommand("COMPLETE_TASK", title = "빨래"),
            ActionCommand("POSTPONE_TASK", title = "빨래", newDate = "2026-12-28"),
            ActionCommand("DELETE_TASK", title = "빨래"),
            ActionCommand("UPDATE_TASK", title = "빨래", newTitle = "이불 빨래", repeatDays = 3),
            ActionCommand("UPDATE_TASK", title = "빨래", newTime = "21:00"),
            ActionCommand("UPDATE_TASK", title = "세탁소 들르기", repeatDays = 7),
            ActionCommand("UPDATE_TASK", title = "세탁소 들르기", newTitle = "수선집 들르기"),
            ActionCommand("ADD_SHOPPING", title = "대파", quantity = "1단"),
            ActionCommand("CHECK_SHOPPING", title = "우유"),
            ActionCommand("DELETE_SHOPPING", title = "우유"),
            ActionCommand("ADD_PANTRY", title = "계란"),
            ActionCommand("ADD_PANTRY", title = "두부", quantity = "한 모"),
            ActionCommand("DELETE_PANTRY", title = "두부"),
            ActionCommand("UPDATE_SHOPPING", title = "우유", newTitle = "두유", quantity = "3개"),
            ActionCommand("UPDATE_PANTRY", title = "두부", newTitle = "순두부", quantity = "1개"),
        ).forEach { command ->
            val asked = sayOne(command)
            val done = if (asked.status == ActionStatus.NEEDS_CONFIRM) sayOne(ActionCommand("CONFIRM")) else asked
            assertEquals(ActionStatus.DONE, done.status, command.kind)
            assertNotEquals(before, snapshot(), command.kind)

            val undone = service.undo(ME, requireNotNull(done.actionId))

            assertEquals(ActionStatus.DONE, undone.status, command.kind)
            assertEquals("UNDO", undone.kind)
            assertFalse(undone.undoable)
            assertEquals(before, snapshot(), command.kind)
            assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, done.actionId).status, command.kind)
        }
    }

    /** ID와 확인 시각을 뺀 모든 값. */
    private fun snapshot() =
        listOf(
            calendar.events.map { it.copy(id = 0) },
            routines.items.map { it.copy(id = 0) }.sortedBy { it.name },
            shopping.items.map { it.copy(id = 0) },
            shopping.owned.map { it.copy(id = 0) },
        )

    @Test
    fun `한 뒤에 대상이 바뀌었으면 덮어쓰지 않는다`() {
        val id = requireNotNull(sayOne(ActionCommand("ADD_SHOPPING", title = "우유")).actionId)
        shopping.items[0] = shopping.items[0].copy(quantity = "3개")

        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, id).status)
        assertEquals("3개", shopping.items.single().quantity)

        shopping.items.clear()
        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, id).status)
    }

    @Test
    fun `말로 고친 뒤 앱에서 시각이나 장소를 바꿨으면 되돌리지 않는다`() {
        routines.add("빨래", due = "2026-12-23")
        val id = requireNotNull(sayOne(ActionCommand("UPDATE_TASK", title = "빨래", newTitle = "이불 빨래")).actionId)
        val renamed = routines.items.single()

        listOf(renamed.copy(repeatTime = LocalTime.of(20, 0)), renamed.copy(location = "지하 세탁실")).forEach {
            routines.items[0] = it
            assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, id).status)
            assertEquals(it, routines.items.single())
        }
    }

    @Test
    fun `되돌릴 값을 JSON으로 저장해도 할 일의 시각과 장소가 남는다`() {
        val mapper = ObjectMapper().findAndRegisterModules()
        routines.add("빨래", due = "2026-12-23")
        val target =
            routines.items
                .single()
                .copy(repeatTime = LocalTime.of(20, 0), location = "지하 세탁실")
                .toTarget()

        assertEquals(target, mapper.readValue(mapper.writeValueAsString(target), ActionTarget::class.java))
    }

    @Test
    fun `함께 한 일 중 바뀐 것만 남기고 나머지는 되돌린다`() {
        say(ActionCommand("ADD_SHOPPING", title = "우유"), ActionCommand("ADD_SHOPPING", title = "두부"))
        shopping.items[0] = shopping.items[0].copy(checked = true)

        assertEquals(setOf(ActionStatus.DONE, ActionStatus.NOT_ALLOWED), say(ActionCommand("UNDO")).map { it.status }.toSet())
        assertEquals(listOf("우유"), shopping.items.map { it.name })
    }

    @Test
    fun `아직 확인하지 않은 일은 되돌릴 수 없다`() {
        shopping.add("우유")
        val id = requireNotNull(sayOne(ActionCommand("DELETE_SHOPPING", title = "우유")).actionId)

        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, id).status)
        assertEquals(ActionStatus.DONE, service.confirm(ME, id).status)
        assertEquals(ActionStatus.NOT_ALLOWED, service.cancel(ME, id).status)
    }

    // 본인 것, 동의

    @Test
    fun `다른 회원의 데이터와 실행 기록은 없는 것과 같다`() {
        shopping.add("우유")
        val mine = requireNotNull(sayOne(ActionCommand("ADD_SHOPPING", title = "두부")).actionId)
        val asked = requireNotNull(sayOne(ActionCommand("DELETE_SHOPPING", title = "우유")).actionId)

        assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand("CHECK_SHOPPING", title = "우유"), memberId = OTHER).single().status)
        assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand("CONFIRM"), memberId = OTHER).single().status)
        assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand("UNDO"), memberId = OTHER).single().status)
        listOf(service::undo, service::confirm, service::cancel).forEach { call ->
            assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { call(OTHER, mine) }.status)
            assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { call(OTHER, asked) }.status)
        }
        assertEquals(ActionStatus.DONE, service.confirm(ME, asked).status)
    }

    @Test
    fun `캘린더 동의나 연동이 없으면 일정을 찾지 않고 추가와 그 되돌리기만 한다`() {
        calendar.add("치과", "2026-12-24", "15:00")
        calendar.integrated = false

        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ActionCommand("DELETE_EVENT", title = "치과")).status)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("ADD_EVENT", title = "미용실", date = "2026-12-24", time = "11:00")).status)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertEquals(listOf("치과"), calendar.events.map { it.title })
    }

    @Test
    fun `물어보거나 고친 뒤 동의를 철회하면 확인과 되돌리기도 하지 않는다`() {
        calendar.add("치과", "2026-12-24", "15:00")
        val updated = requireNotNull(sayOne(ActionCommand("UPDATE_EVENT", title = "치과", newTime = "16:00")).actionId)
        val asked = requireNotNull(sayOne(ActionCommand("DELETE_EVENT", title = "치과")).actionId)
        calendar.integrated = false

        listOf(service.confirm(ME, asked), service.undo(ME, updated)).forEach {
            assertEquals(ActionStatus.NOT_ALLOWED, it.status)
            assertFalse("치과" in it.text)
        }
        assertEquals("16:00", calendar.events.single().startTime())
    }

    @Test
    fun `직접 적은 일정을 AI에 쓰면 연동하지 않아도 말로 찾아 고치고 완료하고 지우고 되돌린다`() {
        calendar.integrated = false
        calendar.manualEvents = true
        calendar.add("치과", "2026-12-23", "08:00")
        val before = snapshot()

        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UPDATE_EVENT", title = "치과", newTime = "16:00")).status)
        assertEquals("16:00", calendar.events.single().startTime())
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertEquals("UPDATE_EVENT", sayOne(ActionCommand("POSTPONE_TASK", title = "치과", newDate = "2026-12-26")).kind)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("COMPLETE_TASK", title = "치과")).status)
        assertNotNull(calendar.events.single().completedAt)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertEquals(before, snapshot())

        val delete = ActionCommand("DELETE_EVENT", title = "치과")
        assertEquals(ActionStatus.NOT_FOUND, say(delete, memberId = OTHER).single().status)
        assertEquals(ActionStatus.NEEDS_CONFIRM, sayOne(delete).status)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("CONFIRM")).status)
        assertTrue(calendar.events.isEmpty())
    }

    @Test
    fun `직접 적은 일정을 AI에 써도 휴대폰 일정은 연동 없이 찾지 못하고 동의를 철회하면 되돌리지도 못한다`() {
        calendar.manualEvents = true
        calendar.add("회의", "2026-12-23", "08:00", externalId = "ios-1")
        // V67 전에 저장해 출처를 모르는 일정은 externalId 없이 DEVICE다.
        calendar.add("옛 약속", "2026-12-23", "08:30")
        calendar.events[1] = calendar.events[1].copy(source = CalendarEventSource.DEVICE)
        val done = requireNotNull(sayOne(ActionCommand("COMPLETE_TASK", title = "회의")).actionId)
        val asked = requireNotNull(sayOne(ActionCommand("DELETE_EVENT", title = "옛 약속")).actionId)
        calendar.integrated = false
        val before = snapshot()

        listOf(service.undo(ME, done), service.confirm(ME, asked)).forEach {
            assertEquals(ActionStatus.NOT_ALLOWED, it.status)
            assertFalse("회의" in it.text || "옛 약속" in it.text)
        }
        listOf("회의", "옛 약속").forEach {
            assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("UPDATE_EVENT", title = it, newTime = "16:00")).status)
            assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("DELETE_EVENT", title = it)).status)
        }
        assertEquals(before, snapshot())
    }

    // 중복, 켜고 끄기, 그 밖

    @Test
    fun `같은 요청이 다시 오면 실행하지 않고 처음 결과를 준다`() {
        val command = ActionCommand("ADD_SHOPPING", title = "우유")
        val first = say(command, key = "same")

        assertEquals(first, say(command, key = "same"))
        assertEquals(first, say(ActionCommand("ADD_SHOPPING", title = "두부"), command, key = "same"))
        assertEquals(1, shopping.items.size)
        say(command, key = "same", memberId = OTHER)
        assertEquals(2, shopping.items.size)
    }

    @Test
    fun `되돌리기를 다시 보내도 그전 일까지 되돌리지 않는다`() {
        sayOne(ActionCommand("ADD_SHOPPING", title = "우유"))
        sayOne(ActionCommand("ADD_SHOPPING", title = "두부"))
        val first = say(ActionCommand("UNDO"), key = "undo")

        assertEquals(first, say(ActionCommand("UNDO"), key = "undo"))
        assertEquals(listOf("우유"), shopping.items.map { it.name })
    }

    @Test
    fun `한 명령이 실패해도 나머지는 한다`() {
        shopping.failOn = "우유"

        val results = say(ActionCommand("ADD_SHOPPING", title = "우유"), ActionCommand("ADD_SHOPPING", title = "두부"))

        assertEquals(listOf(ActionStatus.FAILED, ActionStatus.DONE), results.map { it.status })
        assertNull(results.first().actionId)
    }

    @Test
    fun `모르는 명령은 하지 않은 것으로 답한다`() {
        val result = sayOne(ActionCommand("SEND_TO_FAMILY", title = "우유"))

        assertEquals("SEND_TO_FAMILY", result.kind)
        assertEquals(ActionStatus.INVALID, result.status)
    }

    @Test
    fun `명령이 다섯 개를 넘으면 하나도 하지 않는다`() {
        val commands = Array(6) { ActionCommand("ADD_SHOPPING", title = "우유 $it") }

        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { say(*commands) }.status)
        assertTrue(shopping.items.isEmpty())
    }

    @Test
    fun `설정이 꺼져 있으면 아무것도 하지 않는다`() {
        val off = service(enabled = false)

        assertEquals(emptyList(), off.execute(ME, "off", listOf(ActionCommand("ADD_SHOPPING", title = "우유"))))
        assertTrue(shopping.items.isEmpty())
        assertTrue(actions.rows.isEmpty())
    }

    @Test
    fun `취소하거나 되돌린 뒤에는 대상의 값을 남기지 않는다`() {
        shopping.add("우유")
        sayOne(ActionCommand("DELETE_SHOPPING", title = "우유"))
        sayOne(ActionCommand("CANCEL"))
        sayOne(ActionCommand("CHECK_SHOPPING", title = "우유"))
        assertNotNull(actions.rows.last().detail)
        sayOne(ActionCommand("UNDO"))

        assertTrue(actions.rows.all { it.detail == null })
    }

    @Test
    fun `장보기와 집에 있는 것은 어디에서 넣고 빼는지 말하는 순서로 적는다`() {
        val milk = ActionCommand("ADD_PANTRY", title = "우유")
        assertEquals("집에 있는 물건에 '우유'를 추가했어요.", sayOne(milk).text)
        assertEquals("집에 있는 물건에서 '우유'를 지울까요?", sayOne(milk.copy(kind = "DELETE_PANTRY")).text)
        assertEquals("집에 있는 물건에서 '우유'를 지웠어요.", sayOne(ActionCommand("CONFIRM")).text)
        shopping.add("수박")
        assertEquals("장보기에서 '수박'을 샀다고 표시했어요.", sayOne(ActionCommand("CHECK_SHOPPING", title = "수박")).text)
    }

    @Test
    fun `하루마다 반복하면 매일이라고 적는다`() {
        val text = sayOne(ActionCommand("ADD_TASK", title = "약 먹기", repeatDays = 1)).text

        assertEquals("'약 먹기' 할 일을 추가했어요. 매일 반복하고 다음 예정일은 12월 24일이에요.", text)
    }

    // 채팅

    @Test
    fun `확인을 기다리는 글은 바로 앞에서 물어본 일이고 10분 안일 때만 준다`() {
        shopping.add("우유")
        val asked = sayOne(ActionCommand("DELETE_SHOPPING", title = "우유"))
        val ids = setOf(requireNotNull(asked.actionId))

        assertEquals("장보기에서 '우유'를 지울까요?", service.findTalkState(ME, ids).pending)
        assertNull(service.findTalkState(ME, emptySet()).pending)
        assertNull(service.findTalkState(OTHER, ids).pending)
        now = now.plus(ACTION_CONFIRM_WINDOW)
        assertNull(service.findTalkState(ME, ids).pending)
    }

    @Test
    fun `통화에서 한 일도 채팅에서 되돌릴 수 있고 되돌렸거나 24시간이 지나면 아니다`() {
        fun canUndo(memberId: Long = ME) = service.findTalkState(memberId, emptySet()).canUndo
        assertFalse(canUndo())
        say(ActionCommand("ADD_SHOPPING", title = "우유"), key = "call:7:a")
        now = now.plusSeconds(1)

        assertTrue(canUndo())
        assertFalse(canUndo(OTHER))
        sayOne(ActionCommand("UNDO"))
        assertFalse(canUndo())
        sayOne(ActionCommand("ADD_SHOPPING", title = "두부"))
        now = now.plus(ACTION_RETENTION)
        assertFalse(canUndo())
    }

    @Test
    fun `이미 처리한 요청이면 처음 결과를 찾는다`() {
        val results = say(ActionCommand("ADD_SHOPPING", title = "우유"), key = "chat:a")

        assertEquals(results, service.findResults(ME, "chat:a"))
        assertNull(service.findResults(OTHER, "chat:a"))
        assertNull(service.findResults(ME, "chat:b"))
    }

    @Test
    fun `저장한 결과는 되돌렸거나 24시간이 지나면 되돌릴 수 없다고 보여 준다`() {
        val added = say(ActionCommand("ADD_SHOPPING", title = "우유"), ActionCommand("ADD_SHOPPING", title = "두부"))
        assertEquals(listOf(added), service.refresh(ME, listOf(added)))

        service.undo(ME, requireNotNull(added.first().actionId))
        val (undone, kept) = service.refresh(ME, listOf(added)).single()
        assertEquals(added.first().copy(actionId = null, undoable = false), undone)
        assertEquals(added.last(), kept)
        assertTrue(service.refresh(OTHER, listOf(added)).single().none { it.undoable || it.actionId != null })

        now = now.plus(ACTION_RETENTION)
        assertFalse(
            service
                .refresh(ME, listOf(added))
                .single()
                .last()
                .undoable,
        )
    }

    @Test
    fun `물어본 일을 확인하면 한 일로, 취소하거나 시간이 지나면 버튼 없이 보여 준다`() {
        shopping.add("우유")
        shopping.add("두부")
        val milk = say(ActionCommand("DELETE_SHOPPING", title = "우유"))
        assertEquals(milk, service.refresh(ME, listOf(milk)).single())

        service.confirm(ME, requireNotNull(milk.single().actionId))
        val done = service.refresh(ME, listOf(milk)).single().single()
        assertEquals(ActionStatus.DONE, done.status)
        assertEquals("장보기에서 '우유'를 지웠어요.", done.text)
        assertTrue(done.undoable)

        val tofu = say(ActionCommand("DELETE_SHOPPING", title = "두부"))
        now = now.plus(ACTION_CONFIRM_WINDOW)
        assertEquals(tofu.single().copy(actionId = null), service.refresh(ME, listOf(tofu)).single().single())
    }
}

private fun RoutineResDto.dueOn(): LocalDate? = nextDueAt?.atZone(KST)?.toLocalDate()

private fun CalendarEventResDto.startDate() = startAt.atZone(KST).toLocalDate().toString()

private fun CalendarEventResDto.startTime() = startAt.atZone(KST).toLocalTime().toString()

private fun at(
    date: String,
    time: String,
): Instant =
    LocalDate
        .parse(date)
        .atTime(LocalTime.parse(time))
        .atZone(KST)
        .toInstant()

private var nextId = 100L

// 가짜는 회원 1의 데이터만 가진다. 다른 회원이 만든 것은 목록에 섞이지만 읽지 못한다.
private class FakeCalendar(
    base: CalendarService = mock(CalendarService::class.java),
) : CalendarService by base {
    val events = mutableListOf<CalendarEventResDto>()
    var integrated = true
    var manualEvents = false

    fun add(
        title: String,
        date: String,
        time: String,
        minutes: Long = 60,
        location: String? = null,
        externalId: String? = null,
    ) {
        val start = at(date, time)
        val source = if (externalId == null) CalendarEventSource.MANUAL else CalendarEventSource.DEVICE
        events +=
            CalendarEventResDto(nextId++, title, start, start.plus(minutes, ChronoUnit.MINUTES), externalId, false, location, source)
    }

    override fun isIntegrated(memberId: Long) = integrated

    override fun canUseForAi(
        memberId: Long,
        source: CalendarEventSource,
    ) = integrated || (manualEvents && source == CalendarEventSource.MANUAL)

    override fun findEvent(
        memberId: Long,
        eventId: Long,
    ) = events.find { it.id == eventId && memberId == ME }

    override fun findEvents(
        memberId: Long,
        from: Instant,
        toExclusive: Instant,
    ) = events
        .filter { memberId == ME && it.startAt >= from && it.startAt < toExclusive && canUseForAi(memberId, it.source) }
        .takeIf { integrated || manualEvents }

    override fun addEvent(
        memberId: Long,
        reqDto: CreateCalendarEventReqDto,
    ): CalendarEventResDto {
        if (reqDto.endAt < reqDto.startAt) throw ExpectedException("종료 시각은 시작 시각보다 앞설 수 없습니다.", HttpStatus.BAD_REQUEST)
        val source = CalendarEventSource.MANUAL
        return CalendarEventResDto(nextId++, reqDto.title, reqDto.startAt, reqDto.endAt, null, reqDto.allDay, reqDto.location, source)
            .also { events += it }
    }

    override fun updateEvent(
        memberId: Long,
        eventId: Long,
        reqDto: UpdateCalendarEventReqDto,
    ): CalendarEventResDto {
        val index = events.indexOfFirst { it.id == eventId }
        events[index] =
            events[index].copy(
                title = reqDto.title,
                startAt = reqDto.startAt,
                endAt = reqDto.endAt,
                allDay = reqDto.allDay,
                location = reqDto.location,
                // 실제 서비스처럼 앞날로 옮기면 완료를 지운다.
                completedAt = events[index].completedAt?.takeIf { it >= reqDto.startAt },
            )
        return events[index]
    }

    override fun changeCompletion(
        memberId: Long,
        eventId: Long,
        completedAt: Instant?,
    ): CalendarEventResDto {
        val index = events.indexOfFirst { it.id == eventId }
        events[index] = events[index].copy(completedAt = completedAt?.let { events[index].completedAt ?: it })
        return events[index]
    }

    override fun deleteEvent(
        memberId: Long,
        eventId: Long,
    ) {
        events.removeIf { it.id == eventId }
    }
}

private class FakeRoutines(
    base: RoutineService = mock(RoutineService::class.java),
) : RoutineService by base {
    val items = mutableListOf<RoutineResDto>()

    fun add(
        name: String,
        due: String,
    ) = save(name, START.minus(7, ChronoUnit.DAYS), at(due, "09:00"))

    fun addOneTime(
        name: String,
        due: String,
    ) = save(name, null, at(due, "18:00"), cycleDays = null)

    private fun save(
        name: String,
        last: Instant?,
        due: Instant,
        cycleDays: Int? = 7,
    ) = RoutineResDto(nextId++, name, RoutineCategory.OTHER, cycleDays, CycleSource.OBSERVED, last, due, START)
        .copy(oneTime = cycleDays == null)
        .also { items += it }

    private fun change(
        id: Long,
        change: (RoutineResDto) -> RoutineResDto,
    ): RoutineResDto {
        val index = items.indexOfFirst { it.id == id }
        items[index] = change(items[index])
        return items[index]
    }

    // 실제 서비스처럼 마친 한 번만 할 일은 목록에 없고 ID로만 찾는다.
    override fun listRoutines(memberId: Long) = items.filter { memberId == ME && it.nextDueAt != null }

    override fun findRoutine(
        memberId: Long,
        routineId: Long,
    ) = items.find { memberId == ME && it.id == routineId }

    override fun createRoutine(
        memberId: Long,
        reqDto: CreateRoutineReqDto,
        detail: RepeatDetail?,
    ): RoutineResDto {
        val time = detail?.time
        val saved =
            reqDto.dueOn?.let { addOneTime(reqDto.name, it.toString()) }
                ?: reqDto.weekdays?.let {
                    val due = nextWeekdayDueAt(it, START.atZone(KST).toLocalDate(), KST, time ?: LocalTime.of(18, 0))
                    save(reqDto.name, null, due, cycleDays = null).copy(oneTime = false, weekdays = it.sorted())
                }
                ?: requireNotNull(reqDto.initialCycleDays).let { save(reqDto.name, START, START.plus(it.toLong(), ChronoUnit.DAYS), it) }
        return change(saved.id) { saved.copy(repeatTime = time, location = detail?.location).atTime(time) }
    }

    private fun RoutineResDto.atTime(time: LocalTime?) =
        copy(nextDueAt = nextDueAt?.let { due -> time?.let { due.atZone(KST).with(it).toInstant() } ?: due })

    override fun completeRoutine(
        memberId: Long,
        routineId: Long,
        completedAt: Instant,
    ) = change(routineId) {
        it.copy(
            lastCompletedAt = completedAt,
            nextDueAt =
                it.cycleDays?.let { days ->
                    completedAt.plus(days.toLong(), ChronoUnit.DAYS)
                },
        )
    }

    override fun postponeRoutine(
        memberId: Long,
        routineId: Long,
        days: Int,
    ) = change(routineId) { it.copy(nextDueAt = it.nextDueAt?.plus(days.toLong(), ChronoUnit.DAYS)) }

    override fun advanceRoutine(
        memberId: Long,
        routineId: Long,
        days: Int,
    ) = change(routineId) { it.copy(nextDueAt = it.nextDueAt?.minus(days.toLong(), ChronoUnit.DAYS)) }

    override fun deleteRoutine(
        memberId: Long,
        routineId: Long,
    ) {
        items.removeIf { it.id == routineId }
    }

    override fun restoreRoutine(
        memberId: Long,
        deleted: RoutineResDto,
    ) = deleted.copy(id = nextId++).also { items += it }

    override fun restoreSchedule(
        memberId: Long,
        routineId: Long,
        before: RoutineResDto,
        changedAt: Instant,
    ) = change(routineId) { it.copy(lastCompletedAt = before.lastCompletedAt, nextDueAt = before.nextDueAt) }

    override fun updateRoutine(
        memberId: Long,
        routineId: Long,
        reqDto: UpdateRoutineReqDto,
        detail: RepeatDetail?,
    ) = change(routineId) {
        val named = it.copy(name = reqDto.name ?: it.name)
        val renamed = if (detail == null) named else named.copy(repeatTime = detail.time, location = detail.location).atTime(detail.time)
        reqDto.weekdays?.let { weekdays ->
            val due = nextWeekdayDueAt(weekdays, START.atZone(KST).toLocalDate(), KST, renamed.repeatTime ?: LocalTime.of(18, 0))
            return@change renamed.copy(cycleDays = null, oneTime = false, weekdays = weekdays.sorted(), nextDueAt = due)
        }
        val days = reqDto.cycleDays ?: return@change renamed
        val last = it.lastCompletedAt ?: START
        renamed.copy(cycleDays = days, oneTime = false, lastCompletedAt = last, nextDueAt = last.plus(days.toLong(), ChronoUnit.DAYS))
    }

    override fun restoreRepeat(
        memberId: Long,
        before: RoutineResDto,
    ) = change(before.id) { before }
}

private class FakeShopping(
    base: ShoppingService = mock(ShoppingService::class.java),
) : ShoppingService by base {
    val items = mutableListOf<ShoppingItemResDto>()
    val owned = mutableListOf<OwnedItemResDto>()
    var failOn: String? = null

    fun add(
        name: String,
        quantity: String? = null,
        checked: Boolean = false,
    ) = ShoppingItemResDto(nextId++, name, quantity, checked, ItemSource.MANUAL, null, "", START, ItemCategory.FOOD)
        .also { items += it }

    fun addOwned(
        name: String,
        quantity: String? = null,
    ) = OwnedItemResDto(nextId++, name, START, null, quantity, ItemCategory.FOOD).also { owned += it }

    override fun listItems(memberId: Long) = items.filter { memberId == ME }

    override fun listOwnedItems(memberId: Long) = owned.filter { memberId == ME }

    override fun addItem(
        memberId: Long,
        reqDto: CreateShoppingItemReqDto,
    ): ShoppingItemResDto {
        check(reqDto.name != failOn) { "boom" }
        return add(reqDto.name, reqDto.quantity)
    }

    override fun setChecked(
        memberId: Long,
        itemId: Long,
        checked: Boolean,
    ): ShoppingItemResDto {
        val index = items.indexOfFirst { it.id == itemId }
        items[index] = items[index].copy(checked = checked)
        return items[index]
    }

    override fun updateItem(
        memberId: Long,
        itemId: Long,
        reqDto: UpdateShoppingItemReqDto,
    ): ShoppingItemResDto {
        val index = items.indexOfFirst { it.id == itemId }
        items[index] = items[index].copy(name = reqDto.name, quantity = reqDto.quantity)
        return items[index]
    }

    override fun updateOwnedItem(
        memberId: Long,
        ownedItemId: Long,
        reqDto: CreateOwnedItemReqDto,
    ): OwnedItemResDto {
        val index = owned.indexOfFirst { it.id == ownedItemId }
        owned[index] = owned[index].copy(name = reqDto.name, quantity = reqDto.quantity ?: owned[index].quantity)
        return owned[index]
    }

    override fun deleteItem(
        memberId: Long,
        itemId: Long,
    ) {
        items.removeIf { it.id == itemId }
    }

    override fun restoreItem(
        memberId: Long,
        deleted: ShoppingItemResDto,
    ) = deleted.copy(id = nextId++).also { items += it }

    override fun addOwnedItem(
        memberId: Long,
        reqDto: CreateOwnedItemReqDto,
    ): OwnedItemResDto {
        val index = owned.indexOfFirst { it.name == reqDto.name }
        if (index < 0) return addOwned(reqDto.name, reqDto.quantity)
        owned[index] = owned[index].copy(quantity = reqDto.quantity ?: owned[index].quantity)
        return owned[index]
    }

    override fun deleteOwnedItem(
        memberId: Long,
        ownedItemId: Long,
    ) {
        owned.removeIf { it.id == ownedItemId }
    }

    override fun restoreOwnedItem(
        memberId: Long,
        before: OwnedItemResDto,
    ): OwnedItemResDto {
        val index = owned.indexOfFirst { it.id == before.id }
        if (index < 0) return before.copy(id = nextId++).also { owned += it }
        owned[index] = before
        return before
    }
}

class FakeActions(
    base: AiActionRepository = mock(AiActionRepository::class.java),
) : AiActionRepository by base {
    val rows = mutableListOf<AiAction>()

    override fun lockByMemberId(memberId: Long): String? = null

    override fun <S : AiAction> save(entity: S): S {
        if (entity.id == null) {
            ReflectionTestUtils.setField(entity, "id", nextId++)
            rows += entity
        }
        return entity
    }

    override fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ) = rows.find { it.id == id && it.memberId == memberId }

    override fun findAllByMemberIdAndStateOrderById(
        memberId: Long,
        state: AiActionState,
    ) = rows.filter { it.memberId == memberId && it.state == state }

    override fun findAllByStateOrderById(state: AiActionState) = rows.filter { it.state == state }

    override fun findAllByMemberIdAndKind(
        memberId: Long,
        kind: ActionKind,
    ) = rows.filter { it.memberId == memberId && it.kind == kind }

    override fun findAllByMemberIdAndIdIn(
        memberId: Long,
        ids: Collection<Long>,
    ) = rows.filter { it.memberId == memberId && it.id in ids }

    override fun findAllUnfinishedGuides(limit: Int) =
        rows.filter {
            it.kind == ActionKind.ADD_GUIDE &&
                it.state == AiActionState.DONE &&
                it.detail
                    ?.steps
                    ?.single()
                    ?.after == null
        }

    override fun findFirstByMemberIdAndExecutedAtLessThanOrderByExecutedAtDesc(
        memberId: Long,
        before: Instant,
    ) = rows.filter { it.memberId == memberId && it.executedAt?.isBefore(before) == true }.maxByOrNull { requireNotNull(it.executedAt) }

    override fun findAllByMemberIdAndExecutedAtOrderByIdDesc(
        memberId: Long,
        executedAt: Instant,
    ) = rows.filter { it.memberId == memberId && it.executedAt == executedAt }.sortedByDescending { it.id }
}

class FakeRequests(
    base: AiActionRequestRepository = mock(AiActionRequestRepository::class.java),
) : AiActionRequestRepository by base {
    private val rows = mutableListOf<AiActionRequest>()

    override fun <S : AiActionRequest> save(entity: S): S {
        if (entity.id == null) {
            ReflectionTestUtils.setField(entity, "id", nextId++)
            rows += entity
        }
        return entity
    }

    override fun findByMemberIdAndRequestKey(
        memberId: Long,
        requestKey: String,
    ) = rows.find { it.memberId == memberId && it.requestKey == requestKey }
}
