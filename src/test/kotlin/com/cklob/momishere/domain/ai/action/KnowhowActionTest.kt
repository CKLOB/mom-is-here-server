package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.knowhow.family.ApprovalStatus
import com.cklob.momishere.domain.knowhow.family.CreateFamilyRecipeReqDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeIngredientDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeKind
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeResDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.knowhow.family.QueryFamilyRecipeReqDto
import com.cklob.momishere.domain.knowhow.guide.CreateGuideReqDto
import com.cklob.momishere.domain.knowhow.guide.GuideItemResDto
import com.cklob.momishere.domain.knowhow.guide.GuideResDto
import com.cklob.momishere.domain.knowhow.guide.GuideService
import com.cklob.momishere.domain.knowhow.tip.CreateTipCommand
import com.cklob.momishere.domain.knowhow.tip.MyTipResDto
import com.cklob.momishere.domain.knowhow.tip.QueryMyTipCommand
import com.cklob.momishere.domain.knowhow.tip.QuerySavedTipCommand
import com.cklob.momishere.domain.knowhow.tip.TipMemberReqDto
import com.cklob.momishere.domain.knowhow.tip.TipResDto
import com.cklob.momishere.domain.knowhow.tip.TipReviewStatus
import com.cklob.momishere.domain.knowhow.tip.TipService
import com.cklob.momishere.domain.knowhow.tip.UpdateTipCommand
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import jakarta.validation.Validation
import org.mockito.Mockito.mock
import org.springframework.data.domain.PageImpl
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ME = 1L
private const val OTHER = 2L
private const val PUBLIC_LINE = "검토를 거쳐 모든 사용자에게 공개돼요."

/** 노하우, 가족 레시피와 팁, 생활 가이드를 말로 쓰고 고치기 (#287). */
class KnowhowActionTest {
    private var now = Instant.parse("2026-12-23T00:00:00Z")
    private val clock =
        object : Clock() {
            override fun instant() = now

            override fun getZone(): ZoneId = KST

            override fun withZone(zone: ZoneId) = this
        }
    private val tips = FakeTips()
    private val recipes = FakeRecipes()
    private val guides = FakeGuides()
    private val actions = FakeActions()
    private val notices = FakeNotices()
    private val transactionTemplate = TransactionTemplate(InMemoryTransactionManager())
    private val service = service()
    private val worker =
        GuideActionWorker(
            actions,
            service,
            guides,
            notices,
            mock(MemberService::class.java) { if (it.method.name == "findLanguage") MemberLanguage.KO else null },
            transactionTemplate,
        )
    private var requests = 0

    private fun service(): AiActionService {
        val validator = Validation.buildDefaultValidatorFactory().validator
        val events = EventActions(mock(CalendarService::class.java), validator, clock)
        val tasks = TaskActions(mock(RoutineService::class.java), validator, clock)
        val shopping = ShoppingActions(mock(ShoppingService::class.java), validator)
        return AiActionService(
            actionRepository = actions,
            requestRepository = FakeRequests(),
            handlers =
                listOf(
                    events,
                    tasks,
                    shopping,
                    TipActions(tips, validator),
                    FamilyRecipeActions(recipes, validator),
                    GuideActions(guides, validator),
                    GuideItemActions(guides),
                ),
            eventOrTaskPicker = EventOrTaskPicker(events, tasks, clock),
            transactionTemplate = transactionTemplate,
            properties = AiActionProperties(enabled = true),
            clock = clock,
        )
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

    private fun canUndo(): Boolean {
        now = now.plusSeconds(1)
        return service.findTalkState(ME, emptySet()).canUndo
    }

    // 노하우

    @Test
    fun `노하우는 제목과 본문과 누가 보는지를 알리고 확인한 뒤에만 올린다`() {
        val asked = sayOne(ActionCommand("ADD_TIP", title = "흰옷 얼룩 빼기", body = "과탄산소다를 따뜻한 물에 풀어 담가 둔다."))

        assertEquals(ActionStatus.NEEDS_CONFIRM, asked.status)
        assertEquals("'흰옷 얼룩 빼기' 노하우를 올릴까요? $PUBLIC_LINE 내용: 과탄산소다를 따뜻한 물에 풀어 담가 둔다.", asked.text)
        assertEquals(asked.text, service.findTalkState(ME, setOf(requireNotNull(asked.actionId))).pending)
        assertTrue(tips.rows.isEmpty())

        val done = confirm()

        assertEquals("'흰옷 얼룩 빼기' 노하우를 올렸어요. $PUBLIC_LINE", done.text)
        assertTrue(done.undoable)
        assertEquals("흰옷 얼룩 빼기" to "과탄산소다를 따뜻한 물에 풀어 담가 둔다.", tips.rows.single().let { it.title to it.body })
        assertEquals("'흰옷 얼룩 빼기' 노하우 추가를 되돌렸어요.", sayOne(ActionCommand("UNDO")).text)
        assertTrue(tips.rows.isEmpty())
    }

    @Test
    fun `제목과 본문이 길어도 끝까지 알리고 2000자를 넘으면 묻지 않는다`() {
        val title = "제목".repeat(100)
        val body = "가나다라마바사아자차".repeat(170)
        val asked = sayOne(ActionCommand("ADD_TIP", title = title, body = body))

        assertEquals("'$title' 노하우를 올릴까요? $PUBLIC_LINE 내용: $body", asked.text)
        assertEquals(ActionStatus.DONE, confirm().status)
        assertEquals(body, tips.rows.single().body)
        val newTitle = title.reversed()
        val changed = sayOne(ActionCommand("UPDATE_TIP", title = "제목", newTitle = newTitle, body = body.take(1000)))
        assertTrue(changed.text.endsWith("바꿀 값: 이름 '$newTitle', 내용 ${body.take(1000)}"), changed.text)

        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ADD_TIP", title = "긴 글", body = body.repeat(2))).status)
        assertEquals(ActionStatus.NOT_FOUND, confirm().status)
        assertEquals(1, tips.rows.size)
    }

    @Test
    fun `가족 레시피는 재료와 순서를 끝까지 알리고 2000자를 넘으면 묻지 않는다`() {
        val steps = (1..10).map { "$it 번째 순서는 " + "천천히 저어요 ".repeat(8).trim() }
        val asked = sayOne(stew.copy(steps = steps))

        assertTrue(asked.text.endsWith(steps.withIndex().joinToString(" ", prefix = "순서 ") { (i, step) -> "${i + 1}. $step" }), asked.text)
        assertEquals(ActionStatus.INVALID, sayOne(stew.copy(steps = steps + List(5) { "가".repeat(400) })).status)
        assertEquals(ActionStatus.NOT_FOUND, confirm().status)
        assertTrue(recipes.rows.isEmpty())
    }

    @Test
    fun `컨트롤러가 거절할 노하우는 묻지 않고 이유를 준다`() {
        val results =
            say(
                ActionCommand("ADD_TIP", body = "본문"),
                ActionCommand("ADD_TIP", title = "제목"),
                ActionCommand("ADD_TIP", title = "가".repeat(201), body = "본문"),
                ActionCommand("ADD_TIP", title = "제목", body = "가".repeat(5001)),
                ActionCommand("ADD_TIP", title = "제목", body = "궁금하면 010-1234-5678로 전화하세요"),
            )

        assertEquals(List(5) { ActionStatus.INVALID }, results.map { it.status })
        assertTrue("전화번호" in results.last().text)
        assertEquals(ActionStatus.NOT_FOUND, confirm().status)
        assertTrue(tips.rows.isEmpty())
    }

    @Test
    fun `노하우를 취소하면 올리지 않고 무엇을 하지 않는지 말한다`() {
        sayOne(ActionCommand("ADD_TIP", title = "얼룩 빼기", body = "담가 둔다"))

        assertEquals("'얼룩 빼기' 노하우 추가를 하지 않기로 했어요.", sayOne(ActionCommand("CANCEL")).text)
        assertTrue(actions.rows.all { it.detail == null })
        assertTrue(tips.rows.isEmpty())
    }

    @Test
    fun `노하우 고치기는 말한 값만 바꾸고 되돌릴 수 없다고 알린다`() {
        tips.add("얼룩 빼기", "담가 둔다", source = "살림 책")

        val asked = sayOne(ActionCommand("UPDATE_TIP", title = "얼룩", newTitle = "흰옷 얼룩 빼기"))
        assertEquals("'얼룩 빼기' 노하우를 고칠까요? $PUBLIC_LINE 고치면 되돌릴 수 없어요. 바꿀 값: 이름 '흰옷 얼룩 빼기'", asked.text)
        // 묻는 사이 검토가 끝나도 내용이 같으면 고친다.
        tips.rows[0] = tips.rows[0].copy(reviewStatus = TipReviewStatus.PUBLISHED)
        val done = confirm()

        assertEquals(ActionStatus.DONE, done.status)
        assertFalse(done.undoable)
        assertEquals(listOf("흰옷 얼룩 빼기", "담가 둔다", "살림 책"), tips.rows.single().let { listOf(it.title, it.body, it.source) })
        assertFalse(canUndo())
        val undo = sayOne(ActionCommand("UNDO"))
        assertEquals(ActionStatus.NOT_ALLOWED, undo.status)
        assertEquals("'얼룩 빼기' 노하우 변경은 되돌릴 수 없어요.", undo.text)
        assertEquals("흰옷 얼룩 빼기", tips.rows.single().title)
    }

    @Test
    fun `바꿀 값이 없거나 묻는 사이 내용이 바뀌면 고치지 않는다`() {
        tips.add("얼룩 빼기", "담가 둔다")
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_TIP", title = "얼룩")).status)

        val asked = sayOne(ActionCommand("UPDATE_TIP", title = "얼룩", newTitle = "얼룩 삶기", body = "삶는다"))
        assertTrue(asked.text.endsWith("바꿀 값: 이름 '얼룩 삶기', 내용 삶는다"), asked.text)
        tips.rows[0] = tips.rows[0].copy(body = "앱에서 고친 글")

        assertEquals(ActionStatus.NOT_ALLOWED, confirm().status)
        assertEquals("앱에서 고친 글", tips.rows.single().body)
    }

    @Test
    fun `공개한 글은 한 번에 하나만 고친다`() {
        tips.add("얼룩 빼기", "담가 둔다")
        tips.add("얼룩 지우기", "삶는다")

        assertEquals(ActionStatus.AMBIGUOUS, sayOne(ActionCommand("UPDATE_TIP", title = "얼룩", body = "버린다", all = true)).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("UPDATE_TIP", body = "버린다", all = true)).status)
    }

    @Test
    fun `노하우를 지우면 되돌릴 수 없다고 묻고 지운 뒤 되돌리지 못한다`() {
        tips.add("얼룩 빼기", "담가 둔다")

        val asked = sayOne(ActionCommand("DELETE_TIP", title = "얼룩 빼기"))
        assertEquals("'얼룩 빼기' 노하우를 지울까요? 지우면 되돌릴 수 없어요.", asked.text)
        val done = service.confirm(ME, requireNotNull(asked.actionId))

        assertEquals("'얼룩 빼기' 노하우를 지웠어요.", done.text)
        assertFalse(done.undoable)
        assertEquals(done, service.confirm(ME, asked.actionId))
        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, asked.actionId).status)
        val shown = service.refresh(ME, listOf(listOf(asked))).single().single()
        assertEquals(ActionStatus.DONE, shown.status)
        assertNull(shown.actionId)
        assertFalse(shown.undoable)
    }

    @Test
    fun `다른 회원의 노하우는 고치거나 지우지 못하고 저장만 할 수 있다`() {
        tips.add("얼룩 빼기", "담가 둔다", memberId = OTHER)

        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("UPDATE_TIP", title = "얼룩 빼기", body = "버린다")).status)
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("DELETE_TIP", title = "얼룩 빼기")).status)
        assertEquals("'얼룩 빼기' 노하우를 찾지 못했어요.", sayOne(ActionCommand("DELETE_TIP", title = "얼룩 빼기")).text)

        val saved = sayOne(ActionCommand("SAVE_TIP", title = "얼룩빼기"))
        assertEquals("'얼룩 빼기' 노하우를 저장했어요.", saved.text)
        assertTrue(saved.undoable)
        assertEquals("'얼룩 빼기' 노하우 저장을 되돌렸어요.", sayOne(ActionCommand("UNDO")).text)
        assertTrue(tips.saves.isEmpty())
        // 다른 사람의 글은 이름만 남긴다.
        sayOne(ActionCommand("SAVE_TIP", title = "얼룩빼기"))
        assertFalse(
            "담가 둔다" in
                actions.rows
                    .last()
                    .detail
                    .toString(),
        )
    }

    @Test
    fun `이미 저장한 노하우는 다시 저장하지 않아 되돌리기로 사라지지 않는다`() {
        val id = tips.add("얼룩 빼기", "담가 둔다", memberId = OTHER)
        tips.saves += id to ME

        val result = sayOne(ActionCommand("SAVE_TIP", title = "얼룩 빼기"))

        assertEquals(ActionStatus.NOT_ALLOWED to "'얼룩 빼기' 노하우는 이미 저장했어요.", result.status to result.text)
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("UNDO")).status)
        assertEquals(setOf(id to ME), tips.saves)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("SAVE_TIP", all = true)).status)
    }

    @Test
    fun `저장 취소는 내가 저장한 것만 하고 글이 내려갔으면 되돌리지 않는다`() {
        val id = tips.add("얼룩 빼기", "담가 둔다", memberId = OTHER)
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("UNSAVE_TIP", title = "얼룩")).status)
        tips.saves += id to ME

        val done = sayOne(ActionCommand("UNSAVE_TIP", title = "얼룩"))
        assertEquals("'얼룩 빼기' 노하우 저장을 취소했어요.", done.text)
        assertTrue(tips.saves.isEmpty())
        tips.rows[0] = tips.rows[0].copy(reviewStatus = TipReviewStatus.HIDDEN)
        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, requireNotNull(done.actionId)).status)
        tips.rows[0] = tips.rows[0].copy(reviewStatus = TipReviewStatus.PUBLISHED)
        assertEquals("'얼룩 빼기' 노하우 저장 취소를 되돌렸어요.", service.undo(ME, done.actionId).text)
        assertEquals(setOf(id to ME), tips.saves)
    }

    @Test
    fun `함께 확인한 일 중 되돌릴 수 없는 것만 남기고 나머지는 되돌린다`() {
        tips.add("얼룩 빼기", "담가 둔다")
        say(ActionCommand("DELETE_TIP", title = "얼룩 빼기"), ActionCommand("ADD_TIP", title = "새 글", body = "본문"))
        say(ActionCommand("CONFIRM"))
        assertTrue(canUndo())

        val undone = say(ActionCommand("UNDO"))

        assertEquals(setOf(ActionStatus.DONE, ActionStatus.NOT_ALLOWED), undone.map { it.status }.toSet())
        assertTrue(tips.rows.isEmpty())
    }

    // 가족 레시피와 팁

    private val stew =
        ActionCommand(
            "ADD_FAMILY_RECIPE",
            title = "된장찌개",
            ingredients = listOf(FamilyRecipeIngredientDto("두부", "반 모"), FamilyRecipeIngredientDto("된장")),
            steps = listOf("물을 끓인다", "된장을 푼다"),
        )

    @Test
    fun `가족 레시피는 볼 가족과 재료와 순서를 알리고 확인한 뒤에 올린다`() {
        recipes.connect("엄마", "아빠")

        val asked = sayOne(stew)

        assertEquals(
            "'된장찌개' 가족 레시피를 올릴까요? 연결된 가족도 볼 수 있어요: 엄마, 아빠. " +
                "내용: 재료 두부 반 모, 된장 / 순서 1. 물을 끓인다 2. 된장을 푼다",
            asked.text,
        )
        assertTrue(recipes.rows.isEmpty())
        val done = confirm()
        assertEquals("'된장찌개' 가족 레시피를 올렸어요. 연결된 가족도 볼 수 있어요: 엄마, 아빠.", done.text)
        assertEquals(FamilyRecipeKind.RECIPE, recipes.rows.single().kind)
        // 가족이 승인해도 내용은 그대로라 되돌릴 수 있다.
        recipes.rows[0] = recipes.rows[0].copy(status = ApprovalStatus.APPROVED, reviewedByMemberId = OTHER)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("UNDO")).status)
        assertTrue(recipes.rows.isEmpty())
    }

    @Test
    fun `재료와 순서를 말하지 않으면 가족 팁이고 연결된 가족이 없으면 나만 본다고 알린다`() {
        val asked = sayOne(ActionCommand("ADD_FAMILY_RECIPE", title = "두부 보관", body = "물에 담가 둔다"))

        assertEquals("'두부 보관' 가족 팁을 올릴까요? 지금은 연결된 가족이 없어 나만 봐요. 내용: 물에 담가 둔다", asked.text)
        confirm()
        assertEquals(FamilyRecipeKind.TIP, recipes.rows.single().kind)
    }

    @Test
    fun `내용이 모자란 가족 레시피는 묻지 않는다`() {
        val results =
            say(
                ActionCommand("ADD_FAMILY_RECIPE", title = "된장찌개"),
                stew.copy(steps = null),
                stew.copy(ingredients = emptyList()),
                stew.copy(steps = listOf("가".repeat(501))),
                stew.copy(title = null),
            ) +
                say(
                    stew.copy(ingredients = listOf(FamilyRecipeIngredientDto("가".repeat(51)))),
                    stew.copy(steps = listOf(" ")),
                )

        assertEquals(List(7) { ActionStatus.INVALID }, results.map { it.status })
        assertEquals(ActionStatus.NOT_FOUND, confirm().status)
    }

    @Test
    fun `묻는 사이 볼 가족이 바뀌면 올리지 않는다`() {
        recipes.connect("엄마")
        sayOne(stew)
        recipes.connect("엄마", "시어머니")

        val result = confirm()

        assertEquals(ActionStatus.NOT_ALLOWED, result.status)
        assertEquals("물어본 뒤에 볼 수 있는 사람이 바뀌어서 하지 않았어요. 다시 말해 주세요.", result.text)
        assertTrue(recipes.rows.isEmpty())
        assertEquals(ActionStatus.NOT_FOUND, confirm().status)
    }

    @Test
    fun `가족 레시피는 말한 값만 고치고 고치기와 지우기는 되돌릴 수 없다`() {
        recipes.connect("엄마")
        recipes.add("된장찌개", cookMinutes = 20)

        val asked = sayOne(ActionCommand("UPDATE_FAMILY_RECIPE", title = "된장찌개", steps = listOf("물을 끓인다", "두부를 넣는다")))
        assertTrue("엄마" in asked.text && "되돌릴 수 없어요" in asked.text && "두부를 넣는다" in asked.text, asked.text)
        assertFalse(confirm().undoable)

        val edited = recipes.rows.single()
        assertEquals(listOf("물을 끓인다", "두부를 넣는다"), edited.steps)
        assertEquals(listOf("된장"), edited.ingredients.map { it.name })
        assertEquals(20, edited.cookMinutes)

        assertEquals("'된장찌개' 가족 레시피를 지울까요? 지우면 되돌릴 수 없어요.", sayOne(ActionCommand("DELETE_FAMILY_RECIPE", title = "된장찌개")).text)
        assertFalse(confirm().undoable)
        assertTrue(recipes.rows.isEmpty())
    }

    @Test
    fun `가족이 올린 레시피는 고치거나 지우지 못한다`() {
        recipes.add("된장찌개", author = OTHER)

        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("UPDATE_FAMILY_RECIPE", title = "된장찌개", body = "맛있다")).status)
        val missing = sayOne(ActionCommand("DELETE_FAMILY_RECIPE", title = "된장찌개"))
        assertEquals("'된장찌개' 가족 레시피나 팁을 찾지 못했어요.", missing.text)
        assertEquals(1, recipes.rows.size)
    }

    // 생활 가이드

    @Test
    fun `가이드는 AI를 기다리지 않고 바로 답하고 뒤에서 만들어 알린다`() {
        val started = sayOne(ActionCommand("ADD_GUIDE", title = "흰옷 빨래하는 법"))

        assertEquals("'흰옷 빨래하는 법' 생활 가이드를 만들기 시작했어요. 잠시 뒤 노하우에서 볼 수 있어요.", started.text)
        assertEquals(ActionStatus.DONE, started.status)
        assertTrue(started.undoable)
        assertEquals(0, guides.asked.size)

        worker.flush()

        assertEquals("흰옷 빨래하는 법" to TxState.NONE, guides.asked.single())
        val guide = guides.rows.single()
        val notice = notices.saved.single()
        assertEquals(listOf(ME, "'흰옷 빨래하는 법' 생활 가이드를 만들었어요.", "/knowhow/guides/${guide.id}"), notice)
        assertEquals(listOf(TxState.NONE), notices.pushed)
        val shown = service.refresh(ME, listOf(listOf(started))).single().single()
        assertEquals("'흰옷 빨래하는 법' 생활 가이드를 만들었어요. 노하우에서 볼 수 있어요.", shown.text)
        assertTrue(shown.undoable)
        worker.flush()
        assertEquals(1, guides.asked.size)
        assertEquals("'흰옷 빨래하는 법' 생활 가이드 추가를 되돌렸어요.", sayOne(ActionCommand("UNDO")).text)
        assertTrue(guides.rows.isEmpty())
    }

    @Test
    fun `만드는 사이 되돌리거나 탈퇴하면 만든 가이드를 버리고 알리지 않는다`() {
        val before = sayOne(ActionCommand("ADD_GUIDE", title = "이불 빨래"))
        assertEquals(ActionStatus.DONE, service.undo(ME, requireNotNull(before.actionId)).status)
        worker.flush()
        assertTrue(guides.asked.isEmpty())

        val during = sayOne(ActionCommand("ADD_GUIDE", title = "이불 빨래"))
        guides.onCreate = { service.undo(ME, requireNotNull(during.actionId)) }
        worker.flush()
        assertTrue(guides.rows.isEmpty())

        sayOne(ActionCommand("ADD_GUIDE", title = "이불 빨래"))
        guides.onCreate = { actions.rows.clear() }
        worker.flush()
        assertTrue(guides.rows.isEmpty())
        assertTrue(notices.saved.isEmpty())
    }

    @Test
    fun `가이드를 만들지 못하면 알리고 다시 부르지 않는다`() {
        val started = sayOne(ActionCommand("ADD_GUIDE", title = "이불 빨래"))
        guides.onCreate = { throw ExpectedException("AI 처리에 실패했습니다.", HttpStatus.BAD_GATEWAY) }

        worker.flush()
        worker.flush()

        assertEquals(1, guides.asked.size)
        assertEquals("'이불 빨래' 생활 가이드를 만들지 못했어요. 다시 말해 주세요.", notices.saved.single()[1])
        val shown = service.refresh(ME, listOf(listOf(started))).single().single()
        assertEquals(ActionStatus.FAILED to "생활 가이드를 만들지 못했어요. 다시 말해 주세요.", shown.status to shown.text)
        assertFalse(shown.undoable)
        assertNull(shown.actionId)
        assertEquals(ActionStatus.NOT_ALLOWED, service.undo(ME, requireNotNull(started.actionId)).status)
    }

    @Test
    fun `서버를 내리느라 멈추면 실패로 끝내지 않고 다시 띄운 뒤 만든다`() {
        sayOne(ActionCommand("ADD_GUIDE", title = "이불 빨래"))
        guides.onCreate = {
            Thread.currentThread().interrupt()
            error("interrupted")
        }
        worker.flush()
        assertTrue(notices.saved.isEmpty())

        guides.onCreate = {}
        worker.flush()

        assertEquals("이불 빨래", guides.rows.single().title)
        assertEquals(1, notices.saved.size)
    }

    @Test
    fun `가이드 하나를 만들지 못해도 다른 회원의 가이드는 만든다`() {
        sayOne(ActionCommand("ADD_GUIDE", title = "실패"))
        say(ActionCommand("ADD_GUIDE", title = "이불 빨래"), memberId = OTHER)
        guides.onCreate = { if (it == "실패") error("boom") }

        worker.flush()

        assertEquals(listOf(OTHER to "이불 빨래"), guides.rows.map { guides.owners[it.id] to it.title })
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ADD_GUIDE", title = "가".repeat(201))).status)
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("ADD_GUIDE")).status)
    }

    @Test
    fun `가이드 항목은 바로 체크하고 되돌릴 수 있다`() {
        guides.add("흰옷 빨래", "과탄산소다 두 스푼", "40도 물에 담그기")

        val done = sayOne(ActionCommand("CHECK_GUIDE_ITEM", body = "과탄산소다"))

        assertEquals("'과탄산소다 두 스푼' 생활 가이드 항목을 체크했어요.", done.text)
        assertEquals(listOf(true, false), guides.checks())
        assertEquals(ActionStatus.NOT_FOUND, sayOne(ActionCommand("CHECK_GUIDE_ITEM", body = "과탄산소다")).status)
        assertEquals("'과탄산소다 두 스푼' 생활 가이드 항목 체크를 되돌렸어요.", service.undo(ME, requireNotNull(done.actionId)).text)
        assertEquals(listOf(false, false), guides.checks())
    }

    @Test
    fun `가이드 항목이 여러 가이드에 있으면 묻고 가이드 이름으로 좁힌다`() {
        guides.add("흰옷 빨래", "과탄산소다")
        guides.add("욕실 청소", "과탄산소다", "솔")

        val asked = sayOne(ActionCommand("CHECK_GUIDE_ITEM", body = "과탄산소다"))
        assertEquals("'과탄산소다' 생활 가이드 항목이 2개 있어요. 어느 것인지 알려 주세요.", asked.text)
        assertEquals(setOf("과탄산소다 (흰옷 빨래)", "과탄산소다 (욕실 청소)"), asked.candidates.toSet())
        assertEquals(ActionStatus.INVALID, sayOne(ActionCommand("CHECK_GUIDE_ITEM", title = "욕실 청소")).status)
        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("CHECK_GUIDE_ITEM", title = "욕실", body = "과탄산소다")).status)
        assertEquals(listOf(false, true, false), guides.checks())

        assertEquals(ActionStatus.DONE, sayOne(ActionCommand("CHECK_GUIDE_ITEM", title = "욕실", all = true)).status)
        assertEquals(listOf(false, true, true), guides.checks())
    }

    @Test
    fun `가이드 항목 여러 개는 확인하고 체크한다`() {
        guides.add("흰옷 빨래", "과탄산소다", "솔")

        val asked = sayOne(ActionCommand("CHECK_GUIDE_ITEM", title = "흰옷 빨래", all = true))

        assertEquals("'과탄산소다', '솔' 생활 가이드 항목을 체크할까요?", asked.text)
        assertEquals(listOf(false, false), guides.checks())
        confirm()
        assertEquals(listOf(true, true), guides.checks())
        sayOne(ActionCommand("UNDO"))
        assertEquals(listOf(false, false), guides.checks())
    }

    @Test
    fun `가이드는 확인하고 지우며 되돌리면 체크까지 돌아온다`() {
        guides.add("흰옷 빨래", "과탄산소다", "솔")
        sayOne(ActionCommand("CHECK_GUIDE_ITEM", body = "솔"))

        assertEquals("'흰옷 빨래' 생활 가이드를 지울까요?", sayOne(ActionCommand("DELETE_GUIDE", title = "흰옷")).text)
        assertTrue(confirm().undoable)
        assertTrue(guides.rows.isEmpty())
        assertEquals("'흰옷 빨래' 생활 가이드 삭제를 되돌렸어요.", sayOne(ActionCommand("UNDO")).text)
        assertEquals(listOf(false, true), guides.checks())
    }

    @Test
    fun `다른 회원의 가이드와 물어본 일은 없는 것과 같다`() {
        guides.add("흰옷 빨래", "솔")
        val asked = requireNotNull(sayOne(ActionCommand("DELETE_GUIDE", title = "흰옷 빨래")).actionId)

        assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand("DELETE_GUIDE", title = "흰옷 빨래"), memberId = OTHER).single().status)
        assertEquals(ActionStatus.NOT_FOUND, say(ActionCommand("CHECK_GUIDE_ITEM", body = "솔"), memberId = OTHER).single().status)
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.confirm(OTHER, asked) }.status)
        assertEquals(1, guides.rows.size)
    }
}

// 가이드는 여러 스레드가 함께 만든다.
private val ids = AtomicLong(1000)
private val CREATED = LocalDateTime.of(2026, 12, 1, 9, 0)

private class FakeTips(
    base: TipService = mock(TipService::class.java),
) : TipService by base {
    val rows = mutableListOf<TipResDto>()
    val saves = mutableSetOf<Pair<Long, Long>>()

    fun add(
        title: String,
        body: String,
        source: String? = null,
        memberId: Long = ME,
    ): Long {
        rows += TipResDto(ids.incrementAndGet(), memberId, title, body, source, TipReviewStatus.PUBLISHED, true, null, CREATED)
        return rows.last().id
    }

    override fun create(command: CreateTipCommand): TipResDto {
        add(command.reqDto.title, command.reqDto.body, command.reqDto.source, command.memberId)
        return rows.last()
    }

    override fun update(command: UpdateTipCommand): TipResDto {
        val index = rows.indexOfFirst { it.id == command.tipId && it.memberId == command.memberId }
        rows[index] = rows[index].copy(title = command.reqDto.title, body = command.reqDto.body, source = command.reqDto.source)
        return rows[index]
    }

    override fun delete(reqDto: TipMemberReqDto) {
        check(rows.removeIf { it.id == reqDto.tipId && it.memberId == reqDto.memberId })
    }

    override fun queryMine(command: QueryMyTipCommand) =
        PageImpl(
            rows
                .filter { it.memberId == command.memberId }
                .map { MyTipResDto(it.id, it.memberId, it.title, it.body, it.source, it.reviewStatus, true, null, 0, it.createdAt) },
        )

    override fun querySaved(command: QuerySavedTipCommand) =
        PageImpl(rows.filter { it.reviewStatus == TipReviewStatus.PUBLISHED && (it.id to command.memberId) in saves })

    override fun findPublicByTitle(title: String) = rows.filter { it.reviewStatus == TipReviewStatus.PUBLISHED }

    override fun findPublicTip(tipId: Long) = rows.find { it.id == tipId && it.reviewStatus == TipReviewStatus.PUBLISHED }

    override fun save(reqDto: TipMemberReqDto) {
        saves += reqDto.tipId to reqDto.memberId
    }

    override fun unsave(reqDto: TipMemberReqDto) {
        saves -= reqDto.tipId to reqDto.memberId
    }
}

private class FakeRecipes(
    base: FamilyRecipeService = mock(FamilyRecipeService::class.java),
) : FamilyRecipeService by base {
    val rows = mutableListOf<FamilyRecipeResDto>()
    private var family = emptyList<ConnectionResDto>()

    fun connect(vararg names: String) {
        family = names.mapIndexed { i, name -> ConnectionResDto(i + 1L, i + 10L, RelationType.PARENT, true, displayName = name) }
    }

    fun add(
        title: String,
        author: Long = ME,
        cookMinutes: Int? = null,
    ) {
        val reqDto =
            CreateFamilyRecipeReqDto(
                FamilyRecipeKind.RECIPE,
                title,
                ingredients = listOf(FamilyRecipeIngredientDto("된장")),
                steps = listOf("끓인다"),
                cookMinutes = cookMinutes,
            )
        register(author, reqDto)
    }

    override fun findAudience(memberId: Long) = family

    override fun query(
        memberId: Long,
        reqDto: QueryFamilyRecipeReqDto,
    ) = rows.toList()

    override fun register(
        memberId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ) = toRow(ids.incrementAndGet(), memberId, reqDto).also { rows += it }

    override fun update(
        memberId: Long,
        recipeId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto {
        val index = rows.indexOfFirst { it.id == recipeId && it.authorMemberId == memberId }
        rows[index] = toRow(recipeId, memberId, reqDto).copy(version = rows[index].version + 1)
        return rows[index]
    }

    override fun delete(
        memberId: Long,
        recipeId: Long,
    ) {
        check(rows.removeIf { it.id == recipeId && it.authorMemberId == memberId })
    }

    private fun toRow(
        id: Long,
        memberId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ) = FamilyRecipeResDto(
        id,
        memberId,
        reqDto.kind,
        reqDto.title,
        reqDto.body,
        reqDto.ingredients,
        reqDto.steps,
        ApprovalStatus.PENDING,
        null,
        Instant.parse("2026-12-01T00:00:00.123456789Z"),
        reqDto.cookMinutes,
    )
}

private class FakeGuides(
    base: GuideService = mock(GuideService::class.java),
) : GuideService by base {
    val rows = CopyOnWriteArrayList<GuideResDto>()
    val owners = ConcurrentHashMap<Long, Long>()
    val asked = CopyOnWriteArrayList<Pair<String?, TxState>>()
    var onCreate: (String?) -> Unit = {}

    fun add(
        title: String,
        vararg supplies: String,
        memberId: Long = ME,
    ): GuideResDto {
        val items = supplies.map { GuideItemResDto(ids.incrementAndGet(), it, false) }
        val guide =
            GuideResDto(
                ids.incrementAndGet(),
                title,
                null,
                items,
                emptyList(),
                emptyList(),
                emptyList(),
                Instant.parse("2026-12-01T00:00:00Z"),
            )
        owners[guide.id] = memberId
        rows += guide
        return guide
    }

    fun checks() = rows.flatMap { it.supplies }.map { it.checked }

    override fun createGuide(
        memberId: Long,
        reqDto: CreateGuideReqDto,
    ): GuideResDto {
        asked += reqDto.question to currentTxState()
        val guide = { add(requireNotNull(reqDto.question), "솔", memberId = memberId) }
        onCreate(reqDto.question)
        return guide()
    }

    override fun listGuides(memberId: Long) = rows.filter { owners[it.id] == memberId }

    override fun findGuide(
        memberId: Long,
        guideId: Long,
    ) = listGuides(memberId).find { it.id == guideId }

    override fun deleteGuide(
        memberId: Long,
        guideId: Long,
    ) {
        check(rows.removeIf { it.id == guideId && owners[guideId] == memberId })
    }

    override fun setItemChecked(
        memberId: Long,
        guideId: Long,
        itemId: Long,
        checked: Boolean,
    ): GuideResDto {
        val index = rows.indexOfFirst { it.id == guideId && owners[guideId] == memberId }
        rows[index] =
            rows[index].copy(supplies = rows[index].supplies.map { if (it.id == itemId) it.copy(checked = checked) else it })
        return rows[index]
    }

    override fun restoreGuide(
        memberId: Long,
        deleted: GuideResDto,
    ): GuideResDto {
        val guide = deleted.copy(id = ids.incrementAndGet())
        owners[guide.id] = memberId
        rows += guide
        return guide
    }
}

private class FakeNotices(
    base: NotificationService = mock(NotificationService::class.java),
) : NotificationService by base {
    val saved = CopyOnWriteArrayList<List<Any?>>()
    val pushed = CopyOnWriteArrayList<TxState>()

    override fun saveNotice(
        memberId: Long,
        title: String,
        body: String,
        kind: NotificationKind,
        deepLink: String?,
    ): PushMessage {
        saved += listOf(memberId, body, deepLink)
        return PushMessage(emptyMap(), title, body, emptyMap())
    }

    override fun sendPush(push: PushMessage) {
        pushed += currentTxState()
    }
}
