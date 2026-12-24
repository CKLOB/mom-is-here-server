package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.clone.CloneResDto
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.CloneStatus
import com.cklob.momishere.domain.ai.clone.ListClonesReqDto
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.bill.Bill
import com.cklob.momishere.domain.bill.BillRepository
import com.cklob.momishere.domain.bill.BillServiceImpl
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.connect.AnswerParentQuestionReqDto
import com.cklob.momishere.domain.connect.AskParentReqDto
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.ParentQuestionResDto
import com.cklob.momishere.domain.connect.ParentQuestionService
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.share.CreatePostReqDto
import com.cklob.momishere.domain.share.ShareService
import com.cklob.momishere.domain.share.SharedPostResDto
import com.cklob.momishere.domain.share.UpdatePostReqDto
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.exception.ExpectedException
import jakarta.validation.Validation
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ME = 1L
private const val OTHER = 2L
private const val MOM = 10L
private const val DAD = 11L
private const val CHILD = 20L
private const val FRIEND = 30L

/** 고정 지출, 부모님께 질문과 답변, 소식을 말로 하기 (#288). */
class FamilyActionTest {
    /** 한국 시간 2026-12-23 09:00. */
    private var now = Instant.parse("2026-12-23T00:00:00Z")
    private val clock =
        object : Clock() {
            override fun instant() = now

            override fun getZone(): ZoneId = KST

            override fun withZone(zone: ZoneId) = this
        }
    private val bills = mutableListOf<Bill>()
    private val billService = BillServiceImpl(billRepository(), clock)
    private val questions = FakeQuestions()
    private val posts = FakePosts()
    private val actions = FakeActions()
    private val connections = mutableMapOf<Long, List<ConnectionResDto>>()
    private val withdrawn = mutableSetOf<Long>()
    private val clones = mutableListOf<CloneResDto>()
    private val service = service()
    private var requests = 0

    private fun service(): AiActionService {
        val validator = Validation.buildDefaultValidatorFactory().validator
        val events = EventActions(mock(CalendarService::class.java), validator, clock)
        val tasks = TaskActions(mock(RoutineService::class.java), validator, clock)
        val people =
            ActionPeople(
                mock(ConnectService::class.java) { call -> connections[call.getArgument<Long>(0)].orEmpty() },
                mock(CloneService::class.java) { call ->
                    if (call.method.name != "list") return@mock null
                    val memberId = call.getArgument<ListClonesReqDto>(0).memberId
                    clones.filter { it.childMemberId == memberId || it.parentMemberId == memberId }
                },
            )
        val consents =
            mock(ConsentService::class.java) { call ->
                call.method.name == "hasWithdrawn" &&
                    call.getArgument<ConsentType>(1) == ConsentType.FAMILY_CONNECT &&
                    call.getArgument<Long>(0) in withdrawn
            }
        return AiActionService(
            actionRepository = actions,
            requestRepository = FakeRequests(),
            handlers =
                listOf(
                    events,
                    tasks,
                    BillActions(billService, validator, clock),
                    ParentQuestionActions(questions, people, consents, validator),
                    PostActions(posts, people, validator),
                ),
            eventOrTaskPicker = EventOrTaskPicker(events, tasks, clock),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            properties = AiActionProperties(enabled = true),
            clock = clock,
        )
    }

    private fun billRepository(): BillRepository =
        mock(BillRepository::class.java) { call ->
            when (call.method.name) {
                "findAllByMemberIdOrderByIdAsc" -> bills.filter { it.memberId == call.getArgument<Long>(0) }.sortedBy { it.id }
                "findByIdAndMemberId" ->
                    bills.find { it.id == call.getArgument<Long>(0) && it.memberId == call.getArgument<Long>(1) }
                "save" -> saveBill(call.getArgument(0))
                "delete" -> bills.remove(call.getArgument<Bill>(0)).let { null }
                else -> null
            }
        }

    private fun saveBill(bill: Bill): Bill {
        if (bill.id != null) return bill
        val saved =
            with(bill) { Bill(memberId, name, amount, dayOfMonth, remindDaysBefore, paidThrough, createdAt, ids.incrementAndGet()) }
        bills += saved
        return saved
    }

    private fun bill(
        name: String,
        dayOfMonth: Int,
        amount: Long? = 500_000,
        paidThrough: String? = null,
        memberId: Long = ME,
    ) = saveBill(Bill(memberId, name, amount, dayOfMonth, 5, paidThrough?.let(LocalDate::parse)))

    private fun connection(
        memberId: Long,
        name: String?,
        relation: RelationType = RelationType.PARENT,
        parentId: Long? = memberId.takeIf { relation == RelationType.PARENT },
        shares: Boolean = true,
    ) = ConnectionResDto(memberId + 100, memberId, relation, shares, parentId, name)

    private fun connect(vararg people: ConnectionResDto) {
        connections[ME] = people.toList()
    }

    private fun say(
        vararg commands: ActionCommand,
        memberId: Long = ME,
    ): List<ActionResult> {
        now = now.plusSeconds(1)
        return service.execute(memberId, "r${requests++}", commands.toList())
    }

    private fun sayOne(command: ActionCommand): ActionResult = say(command).single()

    private fun confirm(): ActionResult = sayOne(ActionCommand("CONFIRM"))

    private fun undo(): ActionResult = sayOne(ActionCommand("UNDO"))

    @Test
    fun `빠진 값은 AI가 되물을 수 있게 정한 말로 끝나는 글로 알린다`() {
        connect(connection(MOM, "엄마"), connection(CHILD, "민지", parentId = ME))
        questions.receive(CHILD, "된장찌개 간은?")

        mapOf(
            ActionCommand("ADD_BILL", amount = 500_000, dayOfMonth = 25) to "이름을 알려 주세요.",
            ActionCommand("ADD_BILL", title = "월세", dayOfMonth = 25) to "금액을 알려 주세요.",
            ActionCommand("ADD_BILL", title = "월세", amount = 500_000) to "내는 날을 알려 주세요.",
            ActionCommand("ASK_PARENT") to "내용을 알려 주세요.",
            ActionCommand("ANSWER_PARENT") to "내용을 알려 주세요.",
            ActionCommand("ADD_POST") to "내용을 알려 주세요.",
        ).forEach { (command, end) ->
            val result = sayOne(command)
            assertEquals(ActionStatus.INVALID, result.status)
            assertTrue(result.text.endsWith(end), result.text)
        }
    }

    // 고정 지출

    @Test
    fun `고정 지출은 묻지 않고 바로 추가하고 되돌리면 지운다`() {
        val done = sayOne(ActionCommand("ADD_BILL", title = "월세", amount = 500_000, dayOfMonth = 25))

        assertEquals(ActionStatus.DONE, done.status)
        assertEquals("'월세' 고정 지출을 추가했어요. 매달 25일에 500,000원을 내요.", done.text)
        assertTrue(done.undoable)
        assertEquals(listOf("월세", 500_000L, 25), bills.single().let { listOf(it.name, it.amount, it.dayOfMonth) })
        assertEquals("'월세' 고정 지출 추가를 되돌렸어요.", undo().text)
        assertTrue(bills.isEmpty())
    }

    @Test
    fun `이름이나 금액이나 날이 없거나 틀리면 추가하지 않는다`() {
        val bill = ActionCommand("ADD_BILL", title = "월세", amount = 500_000, dayOfMonth = 25)

        val results =
            say(bill.copy(title = null), bill.copy(amount = null), bill.copy(amount = -1), bill.copy(dayOfMonth = null)) +
                say(bill.copy(dayOfMonth = 0), bill.copy(dayOfMonth = 32), bill.copy(title = "가".repeat(51)))

        assertEquals(List(7) { ActionStatus.INVALID }, results.map { it.status })
        assertTrue(bills.isEmpty())
    }

    @Test
    fun `고정 지출은 말한 값만 고치고 되돌린다`() {
        bill("월세", 25, paidThrough = "2026-12-25")

        val done = sayOne(ActionCommand("UPDATE_BILL", title = "월세", amount = 550_000, dayOfMonth = 20, newTitle = "집세"))

        assertEquals("'월세' 고정 지출을 고쳤어요. 바뀐 값: 이름 '집세', 금액 550,000원, 매달 20일", done.text)
        assertEquals(listOf("집세", 550_000L, 20, 5), bills.single().let { listOf(it.name, it.amount, it.dayOfMonth, it.remindDaysBefore) })
        assertEquals("'월세' 고정 지출 변경을 되돌렸어요.", undo().text)
        assertEquals(listOf("월세", 500_000L, 25, 5), bills.single().let { listOf(it.name, it.amount, it.dayOfMonth, it.remindDaysBefore) })
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_BILL", title = "월세")).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_BILL", title = "월세", dayOfMonth = 40)).status)
    }

    @Test
    fun `냈다고 하면 오늘과 가까운 납부일을 내고 되돌린다`() {
        // 5일이 지났고 다음 5일은 멀다. 앱처럼 다음 납부일을 냈다고 하면 다음 달 알림이 사라진다.
        bill("전기세", 5)
        bill("월세", 25)

        val late = sayOne(ActionCommand("PAY_BILL", title = "전기세"))
        assertEquals("'전기세' 고정 지출을 냈다고 표시했어요. 12월 5일 납부일이고 다음 납부일은 2027년 1월 5일이에요.", late.text)
        assertEquals(LocalDate.of(2026, 12, 5), bills.first().paidThrough)
        val early = sayOne(ActionCommand("PAY_BILL", title = "월세"))
        assertEquals(LocalDate.of(2026, 12, 25), bills.last().paidThrough)

        // 하루가 지나도 회원이 바꾼 것이 없으면 되돌린다.
        now = now.plusSeconds(23 * 3600)
        assertEquals("'월세' 고정 지출 납부 표시를 되돌렸어요.", service.undo(ME, requireNotNull(early.actionId)).text)
        assertNull(bills.last().paidThrough)
    }

    @Test
    fun `이미 낸 납부일을 또 냈다고 해도 다음 달까지 내지 않는다`() {
        bill("월세", 25)
        sayOne(ActionCommand("PAY_BILL", title = "월세"))

        val again = sayOne(ActionCommand("PAY_BILL", title = "월세"))

        assertEquals(ActionStatus.NOT_ALLOWED to "'월세' 12월 25일 납부일은 이미 냈다고 표시했어요.", again.status to again.text)
        assertEquals(LocalDate.of(2026, 12, 25), bills.single().paidThrough)
    }

    @Test
    fun `모두 냈다고 하면 아직 내지 않은 것만 확인하고 낸다`() {
        bill("월세", 25)
        bill("관리비", 24)
        bill("전기세", 22, paidThrough = "2026-12-22")

        val asked = sayOne(ActionCommand("PAY_BILL", all = true))

        assertEquals("'관리비', '월세' 고정 지출을 냈다고 표시할까요?", asked.text)
        assertTrue(bills.take(2).all { it.paidThrough == null })
        assertEquals("'관리비', '월세' 고정 지출을 냈다고 표시했어요.", confirm().text)
        assertEquals("아직 내지 않은 고정 지출이 없어요.", sayOne(ActionCommand("PAY_BILL", all = true)).text)
        assertEquals(listOf(25, 24, 22), bills.map { it.paidThrough?.dayOfMonth })
    }

    @Test
    fun `고정 지출은 확인하고 지우며 되돌리면 낸 기록까지 돌아온다`() {
        bill("월세", 25, paidThrough = "2026-12-25")

        assertEquals("'월세' 고정 지출을 지울까요?", sayOne(ActionCommand("DELETE_BILL", title = "월세")).text)
        assertEquals(1, bills.size)
        assertTrue(confirm().undoable)
        assertTrue(bills.isEmpty())
        assertEquals(ActionStatus.DONE, undo().status)
        assertEquals(
            listOf(LocalDate.of(2026, 12, 25), 5, 500_000L),
            bills.single().let { listOf(it.paidThrough, it.remindDaysBefore, it.amount) },
        )
    }

    @Test
    fun `이름이 겹치는 고정 지출은 내는 날로 구분해 묻고 다른 회원의 것은 찾지 않는다`() {
        bill("보험료", 10)
        bill("보험료", 25)
        bill("월세", 25, memberId = OTHER)

        assertEquals(listOf("보험료 (매달 25일)", "보험료 (매달 10일)"), sayOne(ActionCommand("DELETE_BILL", title = "보험료")).candidates)
        assertEquals(ActionStatus.AMBIGUOUS, sayOne(ActionCommand("UPDATE_BILL", title = "보험료", amount = 1, all = true)).status)
        listOf("UPDATE_BILL", "PAY_BILL", "DELETE_BILL").forEach {
            assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand(it, title = "월세", amount = 1)).status, it)
        }
        assertEquals(500_000, bills.last().amount)
    }

    // 부모님께 질문

    @Test
    fun `질문은 받는 사람과 내용을 알리고 확인한 뒤에만 보낸다`() {
        connect(connection(MOM, "김영희"), connection(FRIEND, "민수", RelationType.FRIEND))

        val asked = sayOne(ActionCommand("ASK_PARENT", body = "된장찌개 간은 어떻게 맞춰?", person = "엄마"))

        assertEquals(ActionStatus.NEEDS_CONFIRM, asked.status)
        assertEquals("'김영희'에게 질문을 보낼까요? 보내면 바로 알림이 가요. 내용: 된장찌개 간은 어떻게 맞춰?", asked.text)
        assertEquals(asked.text, service.findTalkState(ME, setOf(requireNotNull(asked.actionId))).pending)
        assertTrue(questions.rows.isEmpty())

        val done = confirm()

        assertEquals("'김영희'에게 질문을 보냈어요.", done.text)
        assertEquals(
            listOf(ME, MOM, "된장찌개 간은 어떻게 맞춰?"),
            questions.rows.single().let { listOf(it.askerMemberId, it.parentMemberId, it.question) },
        )
        assertEquals("'김영희'에게 보낸 질문을 지웠어요. 이미 간 알림은 남아요.", undo().text)
        assertTrue(questions.rows.isEmpty())
    }

    @Test
    fun `질문을 취소하면 보내지 않는다`() {
        connect(connection(MOM, "엄마"))
        sayOne(ActionCommand("ASK_PARENT", body = "질문"))

        assertEquals("'엄마'에게 보내지 않기로 했어요.", sayOne(ActionCommand("CANCEL")).text)
        assertEquals(ActionStatus.NOT_FOUND, confirm().status)
        assertTrue(questions.rows.isEmpty())
    }

    @Test
    fun `받을 부모가 분명하지 않으면 보내지 않고 후보를 준다`() {
        connect(connection(MOM, "김영희"), connection(DAD, "박철수"), connection(FRIEND, "민수", RelationType.FRIEND))

        listOf(null, "엄마", "부모님", "민수", "김영이").forEach { person ->
            val result = sayOne(ActionCommand("ASK_PARENT", body = "질문", person = person))
            assertEquals(ActionStatus.AMBIGUOUS, result.status, "$person")
            assertEquals(listOf("김영희", "박철수"), result.candidates, "$person")
            assertNull(result.actionId)
        }
        assertEquals("'김영희'", sayOne(ActionCommand("ASK_PARENT", body = "질문", person = "영희님")).text.substringBefore("에게"))
        assertTrue(questions.rows.isEmpty())
    }

    @Test
    fun `호칭은 표시 이름과 클론을 만들 때 정한 호칭으로 찾는다`() {
        connect(connection(MOM, "김영희"), connection(DAD, "박철수"))
        clones += CloneResDto(1, ME, DAD, ParentLabel.DAD, CloneStatus.ACTIVE, now, now)

        assertTrue(sayOne(ActionCommand("ASK_PARENT", body = "질문", person = "아버지")).text.startsWith("'박철수'에게"))
        // 한 분이 아빠면 엄마는 다른 한 분이다.
        assertTrue(sayOne(ActionCommand("ASK_PARENT", body = "질문", person = "엄마")).text.startsWith("'김영희'에게"))
        connect(connection(DAD, "아빠"))
        assertEquals(ActionStatus.AMBIGUOUS, sayOne(ActionCommand("ASK_PARENT", body = "질문", person = "엄마")).status)
    }

    @Test
    fun `부모로 연결된 사람이 없거나 질문이 없거나 길면 묻지 않는다`() {
        connect(connection(CHILD, "딸", parentId = ME), connection(FRIEND, "민수", RelationType.FRIEND))
        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ActionCommand("ASK_PARENT", body = "질문")).status)

        connect(connection(MOM, "엄마"))
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ASK_PARENT")).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ASK_PARENT", body = "가".repeat(1001))).status)
        assertEquals(ActionStatus.NOT_FOUND, confirm().status)
    }

    @Test
    fun `묻는 사이 연결이 끊기거나 받는 사람이 바뀌면 보내지 않는다`() {
        val before = connection(MOM, "엄마")
        val changes =
            listOf(
                emptyList(),
                // 이름이 같아도 다른 사람이다.
                listOf(connection(DAD, "엄마")),
                listOf(connection(MOM, "새 이름")),
                listOf(before, connection(DAD, "아빠")),
            )

        changes.forEach { after ->
            connect(before)
            assertEquals(ActionStatus.NEEDS_CONFIRM, sayOne(ActionCommand("ASK_PARENT", body = "질문")).status)
            connections[ME] = after

            val result = confirm()

            assertEquals(ActionStatus.NOT_ALLOWED, result.status)
            assertEquals("물어본 뒤에 볼 수 있는 사람이 바뀌어서 하지 않았어요. 다시 말해 주세요.", result.text)
            // 다시 연결해도 앞에서 물어본 것으로는 보내지 않는다.
            connect(before)
            assertEquals(ActionStatus.NOT_FOUND, confirm().status)
        }
        assertTrue(questions.rows.isEmpty())
    }

    @Test
    fun `답이 달린 질문은 되돌리지 않는다`() {
        connect(connection(MOM, "엄마"))
        sayOne(ActionCommand("ASK_PARENT", body = "질문"))
        confirm()
        questions.rows[0] = questions.rows[0].copy(parentAnswer = "답")

        assertEquals(ActionStatus.NOT_ALLOWED, undo().status)
        assertEquals(1, questions.rows.size)
    }

    // 받은 질문에 답하기

    @Test
    fun `답은 누구의 어떤 질문인지 알리고 확인한 뒤에만 보내며 되돌리지 못한다`() {
        connect(connection(CHILD, "민지", parentId = ME))
        val id = questions.receive(CHILD, "된장찌개 간은 어떻게 맞춰?")

        val asked = sayOne(ActionCommand("ANSWER_PARENT", body = "국간장 한 숟갈", person = "딸"))

        assertEquals(ActionStatus.NEEDS_CONFIRM, asked.status)
        assertEquals("'민지'의 질문 '된장찌개 간은 어떻게 맞춰?'에 답을 보낼까요? 보내면 되돌릴 수 없어요. 내용: 국간장 한 숟갈", asked.text)
        assertNull(questions.answerOf(id))
        val done = confirm()

        assertEquals("'민지'에게 답을 보냈어요.", done.text)
        assertFalse(done.undoable)
        assertEquals("국간장 한 숟갈", questions.answerOf(id))
        // 답을 가족 지식에 넣는 것은 화면에서만 동의한다.
        assertFalse(questions.addedToKnowledge)
        val undone = undo()
        assertEquals(ActionStatus.NOT_ALLOWED to "'민지'에게 보낸 답은 되돌릴 수 없어요.", undone.status to undone.text)
    }

    @Test
    fun `답할 질문이 여럿이면 묻고 질문이나 사람으로 좁힌다`() {
        connections[ME] = listOf(connection(CHILD, "민지", parentId = ME), connection(21, "민수", parentId = ME))
        questions.receive(CHILD, "된장찌개 간은?")
        questions.receive(CHILD, "세탁기 코스는?")
        questions.receive(21, "월세 계약은?")

        val asked = sayOne(ActionCommand("ANSWER_PARENT", body = "답"))
        assertEquals(ActionStatus.AMBIGUOUS, asked.status)
        assertEquals(setOf("된장찌개 간은? (민지)", "세탁기 코스는? (민지)", "월세 계약은? (민수)"), asked.candidates.toSet())
        assertEquals(2, sayOne(ActionCommand("ANSWER_PARENT", body = "답", person = "민지")).candidates.size)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ANSWER_PARENT", body = "답", all = true)).status)
        assertEquals(ActionStatus.AMBIGUOUS, sayOne(ActionCommand("ANSWER_PARENT", body = "답", person = "영수")).status)
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("ANSWER_PARENT", body = "답", title = "김장")).status)
        assertTrue("세탁기 코스는?" in sayOne(ActionCommand("ANSWER_PARENT", body = "답", title = "세탁기")).text)
        assertTrue("월세 계약은?" in sayOne(ActionCommand("ANSWER_PARENT", body = "답", person = "민수")).text)
        assertTrue(questions.rows.all { it.parentAnswer == null })
    }

    @Test
    fun `연결이 끊겼거나 가족 연결 동의를 철회했거나 이미 답한 질문에는 답하지 않는다`() {
        connect(connection(CHILD, "민지", parentId = ME))
        val id = questions.receive(CHILD, "된장찌개 간은?")
        val answer = ActionCommand("ANSWER_PARENT", body = "국간장")
        val stops: List<() -> Unit> =
            listOf(
                { connect() },
                { withdrawn += CHILD },
                { withdrawn += ME },
                { questions.rows[0] = questions.rows[0].copy(parentAnswer = "앱에서 쓴 답") },
            )

        stops.forEach { stop ->
            assertEquals(ActionStatus.NEEDS_CONFIRM, sayOne(answer).status)
            stop()
            val refused = confirm()
            assertEquals(ActionStatus.NOT_ALLOWED, refused.status)
            // 철회하거나 연결을 끊은 사람의 글을 다시 말하지 않는다.
            assertFalse("된장찌개" in refused.text, refused.text)
            val missing = sayOne(answer)
            assertEquals(ActionStatus.NOT_FOUND to "답을 기다리는 질문이 없어요.", missing.status to missing.text)
            connect(connection(CHILD, "민지", parentId = ME))
            withdrawn.clear()
        }
        assertEquals("앱에서 쓴 답", questions.answerOf(id))
    }

    @Test
    fun `물어본 뒤 동의를 철회하거나 연결을 끊으면 확인을 기다리는 글과 다시 준 결과에 질문을 넣지 않는다`() {
        connect(connection(CHILD, "민지", parentId = ME))
        questions.receive(CHILD, "된장찌개 간은?")
        val asked = say(ActionCommand("ANSWER_PARENT", body = "국간장", title = "된장")).single()
        questions.receive(CHILD, "된장 보관은?")
        val key = "r${requests - 1}"

        fun pending() = service.findTalkState(ME, setOf(requireNotNull(asked.actionId))).pending

        fun replayed() = listOf(service.findResults(ME, key), service.execute(ME, key, listOf(ActionCommand("UNDO"))))
        assertEquals(asked.text, pending())
        assertEquals(List(2) { listOf(asked) }, replayed())

        listOf<() -> Unit>({ withdrawn += CHILD }, { connect() }).forEach { stop ->
            stop()
            assertEquals("받은 질문에 답을 보낼까요?", pending())
            assertEquals(List(2) { listOf(asked.copy(text = "받은 질문에 답을 보낼까요?")) }, replayed())
            connect(connection(CHILD, "민지", parentId = ME))
            withdrawn.clear()
        }

        val ambiguous = say(ActionCommand("ANSWER_PARENT", body = "국간장")).single()
        assertEquals(2, ambiguous.candidates.size)
        assertEquals(emptyList(), requireNotNull(service.findResults(ME, "r${requests - 1}")).single().candidates)
    }

    @Test
    fun `다른 회원이 받은 질문과 물어본 일은 없는 것과 같다`() {
        connect(connection(CHILD, "민지", parentId = ME))
        questions.receive(CHILD, "된장찌개 간은?")
        val asked = requireNotNull(sayOne(ActionCommand("ANSWER_PARENT", body = "답")).actionId)

        assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand("ANSWER_PARENT", body = "답"), memberId = OTHER).single().status)
        assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand("CONFIRM"), memberId = OTHER).single().status)
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.confirm(OTHER, asked) }.status)
        assertTrue(questions.rows.all { it.parentAnswer == null })
    }

    // 소식

    @Test
    fun `소식은 받을 사람과 내용을 알리고 확인한 뒤에만 공유를 켠 사람에게 올린다`() {
        connect(
            connection(MOM, "엄마"),
            connection(DAD, "아빠", shares = false),
            connection(FRIEND, "민수", RelationType.FRIEND),
        )

        val asked = sayOne(ActionCommand("ADD_POST", body = "오늘 김장했어요"))

        assertEquals("'엄마', '민수'에게 소식을 올릴까요? 올리면 바로 알림이 가요. 내용: 오늘 김장했어요", asked.text)
        assertTrue(posts.rows.isEmpty())
        val done = confirm()

        assertEquals("'엄마', '민수'에게 소식을 올렸어요.", done.text)
        assertEquals("오늘 김장했어요" to listOf(MOM, FRIEND), posts.rows.single().let { it.caption to it.targetMemberIds })
        assertEquals("'엄마', '민수'에게 올린 소식을 지웠어요. 이미 간 알림은 남아요.", undo().text)
        assertTrue(posts.rows.isEmpty())
    }

    @Test
    fun `소식은 말한 사람에게만 올리고 누구인지 모르면 묻는다`() {
        connect(connection(MOM, "김영희"), connection(DAD, "박철수"), connection(FRIEND, "민수", RelationType.FRIEND))

        fun to(person: String) = sayOne(ActionCommand("ADD_POST", body = "소식", person = person))

        assertTrue(to("민수").text.startsWith("'민수'에게"))
        assertTrue(to("가족").text.startsWith("'김영희', '박철수'에게"))
        assertTrue(to("부모님").text.startsWith("'김영희', '박철수'에게"))
        assertTrue(to("모두").text.startsWith("'김영희', '박철수', '민수'에게"))
        assertEquals(ActionStatus.AMBIGUOUS to listOf("김영희", "박철수"), to("엄마").let { it.status to it.candidates })
        assertEquals(ActionStatus.AMBIGUOUS, to("영수").status)
        assertTrue(posts.rows.isEmpty())
    }

    @Test
    fun `공유를 켠 사람이 없거나 내용이 없거나 길면 소식을 묻지 않는다`() {
        connect(connection(MOM, "엄마", shares = false))
        assertEquals(ActionStatus.NOT_ALLOWED, sayOne(ActionCommand("ADD_POST", body = "소식")).status)

        connect(connection(MOM, "엄마"))
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ADD_POST")).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ADD_POST", body = "가".repeat(501))).status)
        assertEquals(ActionStatus.NOT_FOUND, confirm().status)
    }

    @Test
    fun `묻는 사이 공유를 끄거나 받을 사람이 늘면 소식을 올리지 않는다`() {
        val five = (1..5L).map { connection(40 + it, "가족$it", RelationType.OTHER) }
        val changes =
            listOf(
                listOf(connection(MOM, "엄마", shares = false)) + five,
                five,
                // 이름을 다 적지 않는 네 번째부터의 사람도 본다.
                listOf(connection(MOM, "엄마")) + five.dropLast(1) + connection(50, "가족6", RelationType.OTHER),
            )

        changes.forEach { after ->
            connections[ME] = listOf(connection(MOM, "엄마")) + five
            assertTrue(sayOne(ActionCommand("ADD_POST", body = "소식")).text.startsWith("'엄마', '가족1', '가족2' 외 3명에게"))
            connections[ME] = after
            assertEquals(ActionStatus.NOT_ALLOWED, confirm().status)
        }
        assertTrue(posts.rows.isEmpty())
    }

    @Test
    fun `소식은 지금 볼 수 있는 사람을 알리고 확인한 뒤 글만 고치며 되돌린다`() {
        connect(connection(MOM, "엄마"), connection(DAD, "아빠", shares = false))
        posts.add("오늘 김장했어요", MOM, DAD)

        val asked = sayOne(ActionCommand("UPDATE_POST", title = "김장", body = "어제 김장했어요"))

        assertEquals("'오늘 김장했어요' 소식을 고칠까요? '엄마'도 볼 수 있어요. 바꿀 값: 내용 어제 김장했어요", asked.text)
        assertEquals("'오늘 김장했어요' 소식을 고쳤어요. '엄마'도 볼 수 있어요.", confirm().text)
        assertEquals("어제 김장했어요" to listOf(MOM, DAD), posts.rows.single().let { it.caption to it.targetMemberIds })
        assertEquals("'오늘 김장했어요' 소식 변경을 되돌렸어요.", undo().text)
        assertEquals("오늘 김장했어요", posts.rows.single().caption)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_POST", title = "김장")).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_POST", body = "글", all = true)).status)
    }

    @Test
    fun `고치려는 사이 볼 사람이 바뀌거나 글이 바뀌면 소식을 고치지 않는다`() {
        connect(connection(MOM, "엄마"), connection(DAD, "아빠", shares = false))
        posts.add("오늘 김장했어요", MOM, DAD)
        sayOne(ActionCommand("UPDATE_POST", title = "김장", body = "고친 글"))
        connect(connection(MOM, "엄마"), connection(DAD, "아빠"))
        assertEquals(ActionStatus.NOT_ALLOWED, confirm().status)

        sayOne(ActionCommand("UPDATE_POST", title = "김장", body = "고친 글"))
        posts.rows[0] = posts.rows[0].copy(caption = "앱에서 고친 글")
        val result = confirm()

        assertEquals(ActionStatus.NOT_ALLOWED to "물어본 뒤에 '오늘 김장했어요' 소식이 바뀌었거나 없어져서 하지 않았어요.", result.status to result.text)
        assertEquals("앱에서 고친 글", posts.rows.single().caption)
    }

    @Test
    fun `소식은 확인하고 지우며 되돌리지 못한다`() {
        posts.add("오늘 김장했어요", MOM)

        assertEquals("'오늘 김장했어요' 소식을 지울까요? 지우면 되돌릴 수 없어요.", sayOne(ActionCommand("DELETE_POST", title = "김장")).text)
        assertFalse(confirm().undoable)
        assertTrue(posts.rows.isEmpty())
        assertEquals(ActionStatus.NOT_ALLOWED, undo().status)
    }

    @Test
    fun `올린 뒤 사진을 붙인 소식은 되돌리기로 지우지 않고 다른 회원의 소식은 찾지 않는다`() {
        connect(connection(MOM, "엄마"))
        sayOne(ActionCommand("ADD_POST", body = "오늘 김장했어요"))
        confirm()
        posts.rows[0] = posts.rows[0].copy(hasImage = true)

        assertEquals(ActionStatus.NOT_ALLOWED, undo().status)
        assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand("DELETE_POST", title = "김장"), memberId = OTHER).single().status)
        assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand("UPDATE_POST", title = "김장", body = "글"), memberId = OTHER).single().status)
        assertEquals(1, posts.rows.size)
    }

    @Test
    fun `남에게 가는 글은 길어도 끝까지 알리고 묻는다`() {
        val long = "가나다라마바사아자차".repeat(40)
        connections[ME] = (1..5L).map { connection(it + 40, long, parentId = ME) } + connection(MOM, "엄마")
        questions.receive(41, long)
        posts.add(long, 41, 42, 43, 44)
        val body = "첫 줄이에요.\n" + "아흔한 자가 넘는 글이에요. ".repeat(30) + "마지막 말이에요."

        listOf(
            ActionCommand("ASK_PARENT", body = body),
            ActionCommand("ANSWER_PARENT", body = body),
            ActionCommand("ADD_POST", body = body),
            ActionCommand("UPDATE_POST", title = "가나", body = body),
        ).forEach {
            val asked = sayOne(it)
            assertEquals(ActionStatus.NEEDS_CONFIRM, asked.status, it.kind)
            assertTrue(
                asked.text.endsWith("내용: ${body.replace("\n", " ")}") || asked.text.endsWith("내용 ${body.replace("\n", " ")}"),
                asked.text,
            )
        }
    }

    @Test
    fun `묻는 글이 AI가 읽는 2000자를 넘으면 자르지 않고 앱에서 쓰라고 하며 아무것도 남기지 않는다`() {
        connect(connection(CHILD, "민지", parentId = ME))
        val id = questions.receive(CHILD, "된장찌개 간은?")
        val head = sayOne(ActionCommand("ANSWER_PARENT", body = "답")).text.length - 1
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("CANCEL")).status)
        val kept = actions.rows.size

        val refused = sayOne(ActionCommand("ANSWER_PARENT", body = "가".repeat(2001 - head)))

        assertEquals(ActionStatus.INVALID to "글이 너무 길어서 말로는 보내거나 올릴 수 없어요. 앱에서 직접 써 주세요.", refused.status to refused.text)
        assertNull(refused.actionId)
        assertEquals(kept, actions.rows.size)
        assertEquals(ActionStatus.NOT_FOUND, confirm().status)
        assertNull(questions.answerOf(id))

        val asked = sayOne(ActionCommand("ANSWER_PARENT", body = "가".repeat(2000 - head)))
        assertEquals(ActionStatus.NEEDS_CONFIRM to 2000, asked.status to asked.text.length)
        assertEquals(ActionStatus.DONE, confirm().status)
        assertEquals("가".repeat(2000 - head), questions.answerOf(id))
    }
}

private val ids = AtomicLong(5000)

private class FakeQuestions(
    base: ParentQuestionService = mock(ParentQuestionService::class.java),
) : ParentQuestionService by base {
    val rows = mutableListOf<ParentQuestionResDto>()
    var addedToKnowledge = false

    fun receive(
        asker: Long,
        question: String,
    ): Long = add(asker, ME, question).id

    fun answerOf(id: Long) = rows.single { it.id == id }.parentAnswer

    private fun add(
        asker: Long,
        parent: Long,
        question: String,
    ) = ParentQuestionResDto(ids.incrementAndGet(), asker, parent, question, null, null, null, null, Instant.parse("2026-12-01T00:00:00Z"))
        .also { rows += it }

    override fun ask(
        memberId: Long,
        reqDto: AskParentReqDto,
    ) = add(memberId, reqDto.parentMemberId, reqDto.question)

    override fun answer(
        memberId: Long,
        questionId: Long,
        reqDto: AnswerParentQuestionReqDto,
    ): ParentQuestionResDto {
        val index = rows.indexOfFirst { it.id == questionId && it.parentMemberId == memberId }
        rows[index] = rows[index].copy(parentAnswer = reqDto.answer)
        addedToKnowledge = reqDto.addToFamilyKnowledge
        return rows[index]
    }

    override fun delete(
        memberId: Long,
        questionId: Long,
    ) {
        check(rows.removeIf { it.id == questionId && it.askerMemberId == memberId && it.parentAnswer == null })
    }

    override fun listSent(memberId: Long) = rows.filter { it.askerMemberId == memberId }

    override fun listReceived(memberId: Long) = rows.filter { it.parentMemberId == memberId }
}

private class FakePosts(
    base: ShareService = mock(ShareService::class.java),
) : ShareService by base {
    val rows = mutableListOf<SharedPostResDto>()

    fun add(
        caption: String,
        vararg targets: Long,
    ) = createPost(ME, CreatePostReqDto(caption, targets.toList()))

    override fun createPost(
        memberId: Long,
        reqDto: CreatePostReqDto,
    ) = SharedPostResDto(
        ids.incrementAndGet(),
        memberId,
        reqDto.caption,
        false,
        reqDto.targetMemberIds,
        Instant.parse("2026-12-01T00:00:00Z"),
    ).also { rows += it }

    override fun updatePost(
        memberId: Long,
        postId: Long,
        reqDto: UpdatePostReqDto,
    ): SharedPostResDto {
        val index = rows.indexOfFirst { it.id == postId && it.authorMemberId == memberId }
        rows[index] = rows[index].copy(caption = reqDto.caption)
        return rows[index]
    }

    override fun deletePost(
        memberId: Long,
        postId: Long,
    ) {
        check(rows.removeIf { it.id == postId && it.authorMemberId == memberId })
    }

    override fun listSent(memberId: Long) = rows.filter { it.authorMemberId == memberId }
}
