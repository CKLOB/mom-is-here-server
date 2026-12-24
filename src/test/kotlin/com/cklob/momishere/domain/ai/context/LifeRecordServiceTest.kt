package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.ai.context.RecordTopic.BILL
import com.cklob.momishere.domain.ai.context.RecordTopic.GUIDE
import com.cklob.momishere.domain.ai.context.RecordTopic.MY_TIP
import com.cklob.momishere.domain.ai.context.RecordTopic.RECEIVED_POST
import com.cklob.momishere.domain.ai.context.RecordTopic.RECEIVED_QUESTION
import com.cklob.momishere.domain.ai.context.RecordTopic.SAVED_TIP
import com.cklob.momishere.domain.ai.context.RecordTopic.SENT_POST
import com.cklob.momishere.domain.ai.context.RecordTopic.SENT_QUESTION
import com.cklob.momishere.domain.ai.context.RecordTopic.UNREAD_NOTIFICATION
import com.cklob.momishere.domain.bill.BillResDto
import com.cklob.momishere.domain.bill.BillService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.ParentQuestionResDto
import com.cklob.momishere.domain.connect.ParentQuestionService
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.knowhow.guide.GuideItemResDto
import com.cklob.momishere.domain.knowhow.guide.GuideResDto
import com.cklob.momishere.domain.knowhow.guide.GuideService
import com.cklob.momishere.domain.knowhow.guide.GuideSummaryResDto
import com.cklob.momishere.domain.knowhow.guide.QueryGuideReqDto
import com.cklob.momishere.domain.knowhow.tip.MyTipResDto
import com.cklob.momishere.domain.knowhow.tip.PageReqDto
import com.cklob.momishere.domain.knowhow.tip.QueryMyTipCommand
import com.cklob.momishere.domain.knowhow.tip.QuerySavedTipCommand
import com.cklob.momishere.domain.knowhow.tip.TipResDto
import com.cklob.momishere.domain.knowhow.tip.TipReviewStatus
import com.cklob.momishere.domain.knowhow.tip.TipService
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.UnreadNotificationCountResDto
import com.cklob.momishere.domain.share.ShareService
import com.cklob.momishere.domain.share.SharedPostResDto
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.data.domain.PageImpl
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ME = 1L
private const val MOM = 2L
private const val FRIEND = 3L

class LifeRecordServiceTest {
    private val tipService = mock(TipService::class.java)
    private val guideService = mock(GuideService::class.java)
    private val billService = mock(BillService::class.java)
    private val parentQuestionService = mock(ParentQuestionService::class.java)
    private val shareService = mock(ShareService::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val consentService = mock(ConsentService::class.java)
    private val service =
        LifeRecordService(
            tipService,
            guideService,
            billService,
            parentQuestionService,
            shareService,
            connectService,
            notificationService,
            consentService,
        )

    // UTC로는 2일이지만 한국은 3일이다.
    private val at = Instant.parse("2026-12-02T16:00:00Z")

    private fun find(
        topic: RecordTopic,
        question: String,
        nameOnly: Boolean = false,
        memberId: Long = ME,
    ) = service.find(memberId, RecordAsk(topic, nameOnly), LifeQuestion(question, null, LocalDate.of(2026, 12, 24)))

    @Test
    fun `내가 쓴 노하우는 검수 상태와 숨긴 이유를 함께 넣는다`() {
        given(tipService.queryMine(QueryMyTipCommand(ME, PageReqDto(size = 50)))).willReturn(
            PageImpl(
                listOf(
                    myTip("김치 얼룩 빼기", TipReviewStatus.PENDING),
                    myTip("수건 삶기", TipReviewStatus.HIDDEN, "위험한 방법"),
                ),
            ),
        )

        val all = find(MY_TIP, "내 노하우 뭐 있지?")
        assertEquals(
            listOf("'김치 얼룩 빼기' (검토 중) 찬물에 헹군다", "'수건 삶기' (공개되지 않음, 이유: 위험한 방법) 찬물에 헹군다"),
            all?.items,
        )
        assertEquals(false, all?.byOthers)
        assertEquals(1, find(MY_TIP, "내가 쓴 수건 삶기 노하우 검토 끝났어?")?.items?.size)
    }

    @Test
    fun `저장한 노하우는 다른 사람의 글로 알리고 5개까지만 넣고 본문을 자른다`() {
        given(tipService.querySaved(QuerySavedTipCommand(ME, PageReqDto(size = 50)))).willReturn(
            PageImpl(List(8) { savedTip("팁$it", "가".repeat(5000)) }),
        )

        val saved = assertNotNull(find(SAVED_TIP, "저장한 노하우 보여줘"))
        assertEquals(5, saved.items.size)
        assertTrue(saved.items.all { it.length < 300 && it.endsWith("…") })
        assertEquals(true, saved.byOthers)
    }

    @Test
    fun `가이드는 한 것과 남은 것을 나누고 없는 이름이면 아무것도 넣지 않는다`() {
        given(guideService.queryGuides(ME, QueryGuideReqDto(size = 50))).willReturn(
            PageImpl(listOf(GuideSummaryResDto(7L, "이불 빨래", null, at), GuideSummaryResDto(8L, "욕실 청소", null, at))),
        )
        given(guideService.getGuide(ME, 7L)).willReturn(
            GuideResDto(
                id = 7L,
                title = "이불 빨래",
                routineTaskId = null,
                supplies = listOf(GuideItemResDto(1L, "세제", true)),
                steps = listOf(GuideItemResDto(2L, "돌린다", false)),
                checklist = emptyList(),
                sources = emptyList(),
                createdAt = at,
            ),
        )

        assertEquals(listOf("'이불 빨래' 2개 중 1개 함. 한 것: 세제. 남은 것: 돌린다"), find(GUIDE, "이불 빨래 가이드 어디까지 했지?")?.items)
        assertNull(find(GUIDE, "이사 가이드 알려줘", nameOnly = true))
    }

    @Test
    fun `고정 지출은 이름과 금액과 다음 납부일을 넣고 이름을 말하면 그것만 넣는다`() {
        given(billService.list(ME)).willReturn(
            listOf(bill("월세", 500_000), bill("관리비", null), bill("넷플릭스", 17_000)),
        )

        assertEquals(
            listOf("월세: 500,000원, 다음 납부일 2027년 1월 5일", "관리비: 금액은 적지 않음, 다음 납부일 2027년 1월 5일"),
            find(BILL, "월세랑 관리비 언제 내?", nameOnly = true)?.items,
        )
        assertEquals(3, find(BILL, "이번 달 고정 지출 뭐 있어?")?.items?.size)
        assertNull(find(BILL, "휴지 언제 샀지?", nameOnly = true))
        // 다른 회원의 것은 섞이지 않고, 물어봤는데 없으면 없다고 알린다.
        assertEquals(emptyList(), find(BILL, "고정 지출 뭐 있어?", memberId = FRIEND)?.items)
    }

    @Test
    fun `부모님께 보낸 질문은 답변이 있을 때만 다른 사람의 글로 알린다`() {
        given(parentQuestionService.listSent(ME)).willReturn(
            listOf(sentQuestion("된장찌개 어떻게 끓여?", "두부를 먼저 넣어"), sentQuestion("이불은 언제 빨아?", null)),
        )

        val asked = find(SENT_QUESTION, "엄마한테 보낸 된장찌개 질문 답 왔어?")
        assertEquals(listOf("2026년 12월 3일 김영희님께 보낸 질문: 된장찌개 어떻게 끓여? 답변: 두부를 먼저 넣어"), asked?.items)
        assertEquals(true, asked?.byOthers)
        val waiting = find(SENT_QUESTION, "이불 질문 답 왔어?")
        assertTrue(
            waiting
                ?.items
                ?.single()
                .orEmpty()
                .endsWith("아직 답변 없음"),
        )
        assertEquals(false, waiting?.byOthers)
    }

    @Test
    fun `받은 질문은 누가 보냈고 답했는지 넣는다`() {
        given(parentQuestionService.listReceived(ME)).willReturn(
            listOf(ParentQuestionResDto(1L, FRIEND, ME, "세탁기는?", "AI 답", null, null, null, at, "민수")),
        )

        val received = find(RECEIVED_QUESTION, "나한테 온 질문 있어?")
        assertEquals(listOf("2026년 12월 3일 민수님이 보낸 질문: 세탁기는? 아직 답하지 않음"), received?.items)
        assertEquals(true, received?.byOthers)
    }

    @Test
    fun `받은 소식은 부모님을 물으면 부모님 것만, 기간을 물으면 그 기간 것만 넣는다`() {
        givenConnections()
        given(shareService.listReceived(ME)).willReturn(
            listOf(post(MOM, "김장했다", "김영희"), post(FRIEND, "여행 왔다", "민수", at.plusSeconds(86_400))),
        )

        assertEquals(
            listOf("2026년 12월 4일 민수님이 올린 소식: 여행 왔다", "2026년 12월 3일 부모님(김영희)이 올린 소식: 김장했다"),
            find(RECEIVED_POST, "새 소식 있어?")?.items,
        )
        assertEquals(1, find(RECEIVED_POST, "엄마가 올린 소식 뭐야?")?.items?.size)
        assertEquals(1, find(RECEIVED_POST, "민수가 올린 소식 뭐야?")?.items?.size)
        assertEquals(emptyList(), find(RECEIVED_POST, "어제 올라온 소식 있어?")?.items)
    }

    @Test
    fun `가족 연결 동의를 철회한 사람의 글은 넣지 않고 없다고도 하지 않는다`() {
        givenConnections()
        given(shareService.listReceived(ME)).willReturn(listOf(post(MOM, "김장했다", "김영희")))
        given(parentQuestionService.listSent(ME)).willReturn(
            listOf(sentQuestion("된장찌개 어떻게 끓여?", "두부를 먼저 넣어"), sentQuestion("이불은 언제 빨아?", null)),
        )
        given(consentService.hasWithdrawn(MOM, ConsentType.FAMILY_CONNECT)).willReturn(true)

        assertNull(find(RECEIVED_POST, "엄마가 올린 소식 뭐야?"))
        val sent = find(SENT_QUESTION, "보낸 질문 답 왔어?")
        assertEquals(1, sent?.items?.size)
        assertFalse(sent?.items.toString().contains("두부"))

        // 내가 철회해도 가족의 글은 넣지 않는다. 내 글은 그대로다.
        given(consentService.hasWithdrawn(MOM, ConsentType.FAMILY_CONNECT)).willReturn(false)
        given(consentService.hasWithdrawn(ME, ConsentType.FAMILY_CONNECT)).willReturn(true)
        given(shareService.listSent(ME)).willReturn(listOf(post(ME, "이사했다", "나")))
        assertNull(find(RECEIVED_POST, "엄마가 올린 소식 뭐야?"))
        assertEquals(listOf("2026년 12월 3일 내가 올린 소식: 이사했다"), find(SENT_POST, "내가 올린 소식 뭐야?")?.items)
    }

    @Test
    fun `연결을 끊거나 탈퇴해 앱에서 사라진 소식은 없다고 알린다`() {
        givenConnections()
        given(shareService.listReceived(ME)).willReturn(emptyList())

        assertEquals(emptyList(), find(RECEIVED_POST, "엄마가 올린 소식 뭐야?")?.items)
    }

    @Test
    fun `안 읽은 알림은 수만 넣는다`() {
        given(notificationService.getUnreadCount(ME)).willReturn(UnreadNotificationCountResDto(3))

        assertEquals(listOf("3개"), find(UNREAD_NOTIFICATION, "안 읽은 알림 몇 개야?")?.items)
    }

    private fun givenConnections() =
        given(connectService.listConnections(ME)).willReturn(
            listOf(
                ConnectionResDto(1L, MOM, RelationType.PARENT, true, parentMemberId = MOM, displayName = "김영희"),
                ConnectionResDto(2L, FRIEND, RelationType.FRIEND, true, displayName = "민수"),
            ),
        )

    private fun myTip(
        title: String,
        status: TipReviewStatus,
        hiddenReason: String? = null,
    ) = MyTipResDto(1L, ME, title, "찬물에\n헹군다", null, status, true, hiddenReason, 0L, LocalDateTime.of(2026, 12, 3, 0, 0))

    private fun savedTip(
        title: String,
        body: String,
    ) = TipResDto(1L, 9L, title, body, null, TipReviewStatus.PUBLISHED, true, null, LocalDateTime.of(2026, 12, 3, 0, 0))

    private fun bill(
        name: String,
        amount: Long?,
    ) = BillResDto(1L, name, amount, 5, 3, LocalDate.of(2027, 1, 5))

    private fun sentQuestion(
        question: String,
        answer: String?,
    ) = ParentQuestionResDto(1L, ME, MOM, question, "AI 답", answer, null, null, at, "김영희")

    private fun post(
        author: Long,
        caption: String,
        name: String,
        createdAt: Instant = at,
    ) = SharedPostResDto(1L, author, caption, false, listOf(ME), createdAt, name)
}
