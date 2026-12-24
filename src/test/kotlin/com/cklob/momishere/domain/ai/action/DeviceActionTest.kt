package com.cklob.momishere.domain.ai.action

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import jakarta.validation.Validation
import org.mockito.Mockito.mock
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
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
private const val SECRET = "비밀스러운 문자 내용"
private val ALL = DeviceCapability.entries.toSet()
private val ALARM_7 = ActionCommand("SET_ALARM", time = "07:00")
private val SMS = ActionCommand("SEND_SMS", device = DeviceValues(name = "민수", body = SECRET))
private val SUCCESS = DeviceResultReqDto(DeviceResult.SUCCESS)

/** 폰이 실행하는 명령 (#290). */
class DeviceActionTest {
    /** 한국 시간 2026-12-23 09:00. */
    private var now = Instant.parse("2026-12-23T00:00:00Z")
    private val clock =
        object : Clock() {
            override fun instant() = now

            override fun getZone(): ZoneId = KST

            override fun withZone(zone: ZoneId) = this
        }
    private val actions = FakeActions()
    private val requests = FakeRequests()
    private val service = service(device = true)
    private var count = 0

    private fun service(device: Boolean): AiActionService {
        val validator = Validation.buildDefaultValidatorFactory().validator
        val events = EventActions(mock(CalendarService::class.java), validator, clock)
        val tasks = TaskActions(mock(RoutineService::class.java), validator, clock)
        return AiActionService(
            actionRepository = actions,
            requestRepository = requests,
            handlers = listOf(events, tasks),
            eventOrTaskPicker = EventOrTaskPicker(events, tasks, clock),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            properties = AiActionProperties(enabled = true, device = device),
            clock = clock,
        )
    }

    private fun say(
        vararg commands: ActionCommand,
        capabilities: Set<DeviceCapability>? = ALL,
        key: String = "r${count++}",
        on: AiActionService = service,
    ): List<ActionResult> {
        now = now.plusSeconds(1)
        return on.execute(ME, key, commands.toList(), capabilities)
    }

    private fun sayOne(command: ActionCommand) = say(command).single()

    private fun report(
        result: ActionResult,
        reqDto: DeviceResultReqDto = SUCCESS,
        memberId: Long = ME,
    ): ActionResult {
        now = now.plusSeconds(1)
        return service.reportDevice(memberId, requireNotNull(result.actionId), reqDto)
    }

    private fun assertNotFound(block: () -> Unit) =
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { block() }.status)

    // 줄지 말지

    @Test
    fun `설정이 꺼져 있으면 모르는 명령처럼 답하고 폰에 주지 않는다`() {
        val result = say(ALARM_7, on = service(device = false)).single()

        assertEquals(ActionStatus.INVALID, result.status)
        assertNull(result.device)
        assertTrue(actions.rows.isEmpty())
    }

    @Test
    fun `할 수 있는 일을 보내지 않은 앱에는 폰 명령을 주지 않는다`() {
        val results = say(ALARM_7, SMS, capabilities = null)

        assertEquals(List(2) { ActionStatus.NOT_ALLOWED }, results.map { it.status })
        assertTrue(results.all { "이 폰에서는 아직" in it.text && it.device == null && it.actionId == null })
        assertTrue(actions.rows.isEmpty())
    }

    @Test
    fun `앱 설정에서 끈 일은 주지 않고 설정 화면을 알려 준다`() {
        val result = say(SMS, capabilities = setOf(DeviceCapability.ALARM)).single()

        assertEquals(ActionStatus.NOT_ALLOWED, result.status)
        assertEquals("/my/phone-agent", result.deepLink)
        assertTrue("설정" in result.text)
        assertTrue(actions.rows.isEmpty())
        // 알람은 앱 설정에 없다.
        assertNull(say(ALARM_7, capabilities = emptySet()).single().deepLink)
    }

    @Test
    fun `모르는 capability는 무시하고 보내지 않은 것과 빈 목록은 구분한다`() {
        assertNull(toDeviceCapabilities(null))
        assertEquals(emptySet(), toDeviceCapabilities(listOf("KAKAO")))
        assertEquals(setOf(DeviceCapability.SMS), toDeviceCapabilities(listOf("SMS", "KAKAO", "SMS")))
    }

    // 알람

    @Test
    fun `알람은 폰이 성공을 알린 뒤에만 DONE이다`() {
        val waiting = sayOne(ALARM_7.copy(title = "운동"))

        assertEquals(ActionStatus.WAITING_DEVICE, waiting.status)
        assertEquals("12월 24일 07:00 '운동' 알람을 폰에 맞출게요.", waiting.text)
        assertFalse(waiting.undoable)
        val device = assertNotNull(waiting.device)
        assertEquals(ActionKind.SET_ALARM, device.kind)
        assertEquals(Instant.parse("2026-12-23T22:00:00Z"), device.at)
        assertEquals("운동", device.label)
        assertEquals(now + Duration.ofMinutes(2), device.expiresAt)

        val done = report(waiting)

        assertEquals(ActionStatus.DONE, done.status)
        assertEquals("12월 24일 07:00 '운동' 알람을 맞췄어요.", done.text)
        assertTrue(done.undoable)
        assertNull(done.device)
    }

    @Test
    fun `시각만 말하면 다음에 오는 그 시각이다`() {
        assertEquals(Instant.parse("2026-12-23T01:00:00Z"), sayOne(ActionCommand("SET_ALARM", time = "10:00")).device?.at)
        assertEquals(Instant.parse("2026-12-23T23:59:00Z"), sayOne(ActionCommand("SET_ALARM", time = "08:59")).device?.at)
        // 지금 막 지난 09:00은 내일이다.
        assertEquals(Instant.parse("2026-12-24T00:00:00Z"), sayOne(ActionCommand("SET_ALARM", time = "09:00")).device?.at)
    }

    @Test
    fun `지난 시각과 먼 날짜와 시각 없는 알람은 INVALID다`() {
        val results =
            say(
                ALARM_7.copy(date = "2026-12-23"),
                ALARM_7.copy(date = "2027-01-23"),
                ActionCommand("SET_ALARM"),
                ALARM_7.copy(time = "25:00"),
            )

        assertEquals(List(4) { ActionStatus.INVALID }, results.map { it.status })
        // AI 서비스는 이 글로 끝나면 시각을 되묻는다.
        assertTrue(results[2].text.endsWith("시각을 알려 주세요."))
        assertEquals(ActionStatus.WAITING_DEVICE, sayOne(ALARM_7.copy(date = "2027-01-22")).status)
        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ALARM_7.copy(repeatDays = 1)).status)
        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ALARM_7.copy(weekdays = listOf("TUESDAY"))).status)
    }

    @Test
    fun `오전과 오후가 분명하지 않으면 되묻는다`() {
        val result = sayOne(ActionCommand("SET_ALARM", time = "19:30", device = DeviceValues(amPmUnclear = true)))

        assertEquals(ActionStatus.AMBIGUOUS, result.status)
        assertEquals(listOf("오전 7시 30분", "오후 7시 30분"), result.candidates)
        assertTrue(actions.rows.isEmpty())
    }

    @Test
    fun `알람 취소는 폰이 찾고 모두 지울 때만 묻는다`() {
        val one = sayOne(ActionCommand("CANCEL_ALARM", date = "2026-12-24", time = "07:00"))
        assertEquals(ActionStatus.WAITING_DEVICE, one.status)
        assertEquals("2026-12-24" to "07:00", one.device?.let { it.date to it.time })
        assertEquals(ActionStatus.WAITING_DEVICE, sayOne(ActionCommand("CANCEL_ALARM")).status)

        val all = sayOne(ActionCommand("CANCEL_ALARM", all = true))
        assertEquals(ActionStatus.NEEDS_CONFIRM, all.status)
        assertNull(all.device)
        assertEquals(true, sayOne(ActionCommand("CONFIRM")).device?.all)
    }

    @Test
    fun `알람 되돌리기도 폰이 지웠다고 알린 뒤에만 끝난다`() {
        val alarm = sayOne(ALARM_7)
        report(alarm)
        val alarmId = requireNotNull(alarm.actionId)

        val undo = sayOne(ActionCommand("UNDO"))
        assertEquals("UNDO" to ActionStatus.WAITING_DEVICE, undo.kind to undo.status)
        // 폰은 actionId마다 한 번만 실행하므로 새 번호여야 한다.
        assertNotEquals(alarmId, undo.actionId)
        assertEquals(ActionKind.CANCEL_ALARM to alarmId, undo.device?.let { it.kind to it.alarmActionId })
        assertEquals(undo.actionId, service.undo(ME, alarmId).actionId)

        val done = report(undo)
        assertEquals("UNDO" to ActionStatus.DONE, done.kind to done.status)
        assertFalse(done.undoable)
        assertEquals("이미 되돌린 일이에요.", service.undo(ME, alarmId).text)
        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ActionCommand("UNDO")).status)
        assertEquals(
            ActionStatus.DONE to null,
            service
                .refresh(ME, listOf(listOf(alarm)))
                .single()
                .single()
                .let { it.status to it.actionId },
        )
    }

    @Test
    fun `깨우는 말은 울리기 전인 내 알람에만 만든다`() {
        val alarm = sayOne(ALARM_7)
        val alarmId = requireNotNull(alarm.actionId)
        service.requireAlarm(ME, alarmId)
        report(alarm)
        service.requireAlarm(ME, alarmId)

        assertNotFound { service.requireAlarm(OTHER, alarmId) }
        assertNotFound { service.requireAlarm(ME, 999) }
        assertNotFound { service(device = false).requireAlarm(ME, alarmId) }

        val undo = service.undo(ME, alarmId)
        // 알람을 지우는 일은 알람이 아니다.
        assertNotFound { service.requireAlarm(ME, requireNotNull(undo.actionId)) }
        report(undo)
        assertNotFound { service.requireAlarm(ME, alarmId) }
    }

    @Test
    fun `폰이 맞추지 못했거나 이미 울렸거나 기록이 지난 알람의 깨우는 말은 만들지 않는다`() {
        val failed = sayOne(ALARM_7)
        report(failed, DeviceResultReqDto(DeviceResult.NO_PERMISSION))
        assertNotFound { service.requireAlarm(ME, requireNotNull(failed.actionId)) }

        val sms = sayOne(SMS)
        assertNotFound { service.requireAlarm(ME, requireNotNull(sms.actionId)) }

        val soon = sayOne(ActionCommand("SET_ALARM", time = "10:00"))
        val far = sayOne(ALARM_7.copy(date = "2026-12-30"))
        now = now.plus(Duration.ofHours(2))
        assertNotFound { service.requireAlarm(ME, requireNotNull(soon.actionId)) }
        service.requireAlarm(ME, requireNotNull(far.actionId))
        now = now.plus(Duration.ofHours(23))
        assertNotFound { service.requireAlarm(ME, requireNotNull(far.actionId)) }
    }

    @Test
    fun `되돌리기가 실패하면 알람은 남고 다시 되돌릴 수 있다`() {
        val alarm = sayOne(ALARM_7)
        report(alarm)
        val alarmId = requireNotNull(alarm.actionId)
        val undo = service.undo(ME, alarmId)

        assertEquals(ActionStatus.FAILED, report(undo, DeviceResultReqDto(DeviceResult.FAILED)).status)

        assertNotEquals(undo.actionId, service.undo(ME, alarmId).actionId)
    }

    @Test
    fun `폰이 알리기 전이나 울린 뒤에는 되돌리지 않는다`() {
        val alarm = sayOne(ALARM_7)
        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, requireNotNull(alarm.actionId)).status)
        // 앞서 한 다른 일을 대신 되돌리지 않는다.
        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ActionCommand("UNDO")).status)

        report(alarm)
        now = Instant.parse("2026-12-23T22:00:00Z")
        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, requireNotNull(alarm.actionId)).status)
        assertFalse(
            service
                .refresh(ME, listOf(listOf(alarm)))
                .single()
                .single()
                .undoable,
        )
    }

    // 문자, 전화, 배달

    @Test
    fun `문자는 받는 사람과 내용을 보여 주고 확인한 뒤에만 폰에 준다`() {
        val asked = sayOne(SMS)
        assertEquals(ActionStatus.NEEDS_CONFIRM, asked.status)
        assertEquals("'민수'에게 문자를 보낼까요? 내용: $SECRET", asked.text)
        assertNull(asked.device)
        // 확인하지 않은 일을 폰이 했다고 알려도 받지 않는다.
        assertNotFound { report(asked) }

        val waiting = service.confirm(ME, requireNotNull(asked.actionId))
        assertEquals("CONFIRM" to ActionStatus.WAITING_DEVICE, waiting.kind to waiting.status)
        assertEquals(Triple(ActionKind.SEND_SMS, "민수", SECRET), waiting.device?.let { Triple(it.kind, it.name, it.body) })
        assertEquals(waiting, service.confirm(ME, asked.actionId))

        val done = report(waiting)
        assertEquals("'민수'에게 문자를 보냈어요.", done.text)
        assertFalse(done.undoable)
        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, asked.actionId).status)
        assertEquals(ActionStatus.DONE, service.confirm(ME, asked.actionId).status)
        assertEquals(ActionStatus.NOT_ALLOWED, service.cancel(ME, asked.actionId).status)
    }

    @Test
    fun `말로 확인할 때 그 일을 끈 앱이면 폰에 주지 않는다`() {
        sayOne(SMS)

        val result = say(ActionCommand("CONFIRM"), capabilities = emptySet()).single()

        assertEquals("CONFIRM" to ActionStatus.NOT_ALLOWED, result.kind to result.status)
        assertNull(result.device)
    }

    @Test
    fun `취소하거나 10분이 지난 문자는 폰에 주지 않는다`() {
        val canceled = sayOne(SMS)
        assertEquals(ActionStatus.DONE, service.cancel(ME, requireNotNull(canceled.actionId)).status)
        assertEquals(ActionStatus.NOT_ALLOWED, service.confirm(ME, canceled.actionId).status)

        val late = sayOne(SMS)
        now = now.plus(ACTION_CONFIRM_WINDOW)
        assertEquals(ActionStatus.NOT_FOUND, service.confirm(ME, requireNotNull(late.actionId)).status)
        assertTrue(actions.rows.all { it.detail == null })
    }

    @Test
    fun `번호는 받지 않고 이름이나 내용이 없으면 되묻는다`() {
        fun call(name: String?) = sayOne(ActionCommand("CALL_CONTACT", device = DeviceValues(name = name)))

        listOf("010-1234-5678", "민수 01012345678", "119", "+82 10 1234 5678").forEach {
            assertEquals(ActionStatus.NOT_ALLOWED, call(it).status, it)
        }
        assertTrue(call(null).text.endsWith("이름을 알려 주세요."))
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("SEND_SMS", device = DeviceValues(name = "민수"))).status)
        // 확인할 때 다 읽어 줄 수 없는 내용은 묻지 않는다.
        assertEquals(
            ActionStatus.INVALID,
            sayOne(ActionCommand("SEND_SMS", device = DeviceValues(name = "민수", body = "가".repeat(300)))).status,
        )
        assertTrue(actions.rows.isEmpty())

        val asked = call("엄마")
        assertEquals("'엄마'에게 전화를 걸까요?", asked.text)
        assertEquals("엄마", service.confirm(ME, requireNotNull(asked.actionId)).device?.name)
    }

    @Test
    fun `배달은 가게와 메뉴와 수량을 확인받고 주문했다고 하지 않는다`() {
        val items = listOf(DeliveryItem("김치찌개", options = listOf("안 맵게")), DeliveryItem("공깃밥", 2))
        val asked = sayOne(ActionCommand("FILL_DELIVERY_CART", device = DeviceValues(store = "할매집", items = items)))
        assertEquals(
            "'할매집'의 '김치찌개' 1개(안 맵게), '공깃밥' 2개를 배달 앱 장바구니에 담을까요? 주문과 결제는 하지 않아요.",
            asked.text,
        )

        val waiting = service.confirm(ME, requireNotNull(asked.actionId))
        assertEquals(listOf(1, 2), waiting.device?.items?.map { it.quantity })
        assertTrue("주문과 결제는 하지 않았어요." in report(waiting).text)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("FILL_DELIVERY_CART", device = DeviceValues(items = items))).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("FILL_DELIVERY_CART", device = DeviceValues(store = "할매집"))).status)
    }

    // 앱 열기

    @Test
    fun `앱 열기는 바로 주고 예매나 호출을 했다고 하지 않는다`() {
        fun open(values: DeviceValues) = sayOne(ActionCommand("OPEN_APP", device = values))

        val route = open(DeviceValues(app = "MAP_ROUTE", destination = "강남역", query = "쓰지 않는 값"))
        assertEquals(ActionStatus.WAITING_DEVICE, route.status)
        assertEquals(DeviceApp.MAP_ROUTE to "강남역", route.device?.let { it.app to it.destination })
        assertNull(route.device?.query)
        val taxi = report(open(DeviceValues(app = "TAXI", destination = "집")))
        assertEquals("택시 앱을 열었어요. 호출은 앱에서 직접 해야 해요.", taxi.text)
        val train = DeviceTrain(from = "서울", to = "부산", date = "2026-12-24", time = "09:00", people = 2)
        assertEquals(train, open(DeviceValues(app = "TRAIN", train = train)).device?.train)

        listOf(
            DeviceValues(app = "BANK"),
            DeviceValues(app = "MAP_ROUTE"),
            DeviceValues(app = "SHOPPING", query = "가".repeat(101)),
            DeviceValues(app = "TRAIN", train = train.copy(date = "내일")),
            DeviceValues(app = "TRAIN", train = train.copy(people = 0)),
        ).forEach { assertEquals(ActionStatus.INVALID, open(it).status, it.toString()) }
    }

    @Test
    fun `찾을 말이 없어도 영상과 쇼핑과 지도 앱을 연다`() {
        fun open(
            app: String,
            query: String? = null,
        ) = sayOne(ActionCommand("OPEN_APP", device = DeviceValues(app = app, query = query)))

        mapOf(
            "VIDEO" to "영상 앱을 폰에서 열게요.",
            "SHOPPING" to "쇼핑 앱을 폰에서 열게요. 주문은 앱에서 직접 해야 해요.",
            "MAP_SEARCH" to "지도 앱을 폰에서 열게요.",
        ).forEach { (app, text) ->
            listOf(null, " ").forEach { query ->
                val opened = open(app, query)
                assertEquals(ActionStatus.WAITING_DEVICE to text, opened.status to opened.text)
                assertEquals(app, opened.device?.app?.name)
                assertNull(opened.device?.query)
            }
        }
        val found = open("VIDEO", "김치찌개")
        assertEquals("김치찌개" to "'김치찌개' 영상 앱을 폰에서 열게요.", found.device?.query to found.text)
    }

    // 결과

    @Test
    fun `폰이 하지 못했으면 이유를 알리고 했다고 하지 않는다`() {
        fun told(
            result: DeviceResult,
            reason: String? = null,
        ) = report(service.confirm(ME, requireNotNull(sayOne(SMS).actionId)), DeviceResultReqDto(result, reason))

        assertEquals("'민수'에게 문자를 보내지 못했어요. 폰에서 취소했어요.", told(DeviceResult.REJECTED).text)
        assertEquals("/my/phone-agent", told(DeviceResult.NO_PERMISSION).deepLink)
        val unknownContact = told(DeviceResult.FAILED, "CONTACT_NOT_FOUND")
        assertEquals(ActionStatus.NOT_FOUND, unknownContact.status)
        assertTrue("연락처에서 찾지 못했어요." in unknownContact.text)
        // 모르는 이유는 버린다. 앱이 번호를 넣어도 남지 않는다.
        val dropped = told(DeviceResult.FAILED, "010-1234-5678")
        assertEquals(ActionStatus.FAILED, dropped.status)
        assertFalse("1234" in dropped.text || "1234" in actions.rows.joinToString { it.detail.toString() })
        val unsure = told(DeviceResult.UNKNOWN)
        assertEquals(ActionStatus.FAILED, unsure.status)
        assertEquals("'민수'에게 문자를 보냈는지 확인하지 못했어요. 폰에서 확인해 주세요.", unsure.text)
    }

    @Test
    fun `2분이 지나면 폰 명령을 더 주지 않고 했다고 하지 않는다`() {
        val waiting = say(ALARM_7, key = "call:7:a")
        assertEquals(waiting, service.refresh(ME, listOf(waiting)).single())
        now = now.plus(Duration.ofMinutes(2))

        val expired = service.refresh(ME, listOf(waiting)).single().single()

        assertEquals(ActionStatus.FAILED, expired.status)
        assertNull(expired.device)
        assertNull(expired.actionId)
        assertTrue("확인하지 못했어요" in expired.text)
        // 다시 보낸 요청에도 늦은 명령을 주지 않는다.
        assertEquals(expired, say(ALARM_7, key = "call:7:a").single())
        assertEquals(expired, service.findDeviceResult(ME, requireNotNull(waiting.single().actionId)))
    }

    @Test
    fun `제때 하고 늦게 알린 성공은 사실대로 남긴다`() {
        val waiting = sayOne(ALARM_7)
        now = now.plus(Duration.ofMinutes(5))

        assertEquals(ActionStatus.DONE, report(waiting).status)

        val other = sayOne(ALARM_7)
        now = now.plus(ACTION_RETENTION)
        assertNotFound { report(other) }
    }

    @Test
    fun `같은 명령의 결과를 여러 번 알려도 처음 것만 남는다`() {
        val waiting = sayOne(ALARM_7)
        val first = report(waiting)

        assertEquals(first, report(waiting))
        assertEquals(first, report(waiting, DeviceResultReqDto(DeviceResult.FAILED)))

        val failed = sayOne(ALARM_7)
        report(failed, DeviceResultReqDto(DeviceResult.REJECTED))
        assertEquals(ActionStatus.NOT_ALLOWED, report(failed).status)
    }

    @Test
    fun `다른 회원이나 탈퇴한 회원의 명령은 없는 것과 같다`() {
        val waiting = sayOne(ALARM_7)
        val id = requireNotNull(waiting.actionId)

        assertNotFound { report(waiting, memberId = OTHER) }
        assertNotFound { service.findDeviceResult(OTHER, id) }
        assertNull(
            service
                .refresh(OTHER, listOf(listOf(waiting)))
                .single()
                .single()
                .device,
        )
        assertEquals(ActionStatus.WAITING_DEVICE, service.findDeviceResult(ME, id).status)

        // 탈퇴하면 기록을 바로 지운다.
        actions.rows.clear()
        assertNotFound { report(waiting) }
    }

    @Test
    fun `통화에서 받은 명령의 결과는 물어볼 때마다 지금 상태다`() {
        val waiting = say(ALARM_7, key = "call:7:a").single()
        val id = requireNotNull(waiting.actionId)
        assertEquals(waiting, service.findDeviceResult(ME, id))
        // AI 서비스가 같은 요청을 다시 보내도 명령은 하나다.
        assertEquals(waiting, say(ALARM_7, key = "call:7:a").single())
        assertEquals(1, actions.rows.size)

        report(waiting)

        assertEquals(ActionStatus.DONE, service.findDeviceResult(ME, id).status)
        assertEquals(ActionStatus.DONE, say(ALARM_7, key = "call:7:a").single().status)
    }

    // 기록

    @Test
    fun `문자 내용은 로그와 저장한 결과에 남기지 않고 끝나면 명령에서도 지운다`() {
        val logs = ListAppender<ILoggingEvent>().apply { start() }
        val logger = LoggerFactory.getLogger(AiActionService::class.java.packageName) as Logger
        logger.addAppender(logs)
        try {
            val asked = say(SMS, key = "a").single()
            val waiting = say(ActionCommand("CONFIRM"), key = "b").single()
            assertEquals(SECRET, waiting.device?.body)
            assertFalse(SECRET in requireNotNull(requests.findByMemberIdAndRequestKey(ME, "b")).results.toString())

            report(waiting, DeviceResultReqDto(DeviceResult.FAILED, "NO_SIM"))

            assertFalse(
                SECRET in
                    actions.rows
                        .single { it.id == asked.actionId }
                        .detail
                        .toString(),
            )
            assertTrue(logs.list.any { "SEND_SMS" in it.formattedMessage })
            assertTrue(logs.list.none { SECRET in it.formattedMessage || "민수" in it.formattedMessage })
        } finally {
            logger.detachAppender(logs)
        }
    }

    @Test
    fun `기록을 JSON으로 저장했다가 읽어도 같고 폰 명령이 없는 결과의 모양은 전과 같다`() {
        val mapper = jacksonObjectMapper().registerModule(JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        sayOne(ALARM_7)
        val detail = requireNotNull(actions.rows.single().detail)

        assertEquals(detail, mapper.readValue<ActionDetail>(mapper.writeValueAsString(detail)))
        val plain = mapper.readTree(mapper.writeValueAsString(ActionResult("ADD_EVENT", ActionStatus.DONE, "글")))
        assertEquals(listOf("kind", "status", "text", "actionId", "undoable", "candidates"), plain.fieldNames().asSequence().toList())
    }
}
