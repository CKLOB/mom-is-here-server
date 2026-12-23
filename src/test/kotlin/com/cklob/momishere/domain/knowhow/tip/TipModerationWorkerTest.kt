package com.cklob.momishere.domain.knowhow.tip

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.sun.net.httpserver.HttpServer
import org.mockito.ArgumentMatchers
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.data.domain.PageRequest
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TipModerationWorkerTest {
    private val tipRepository = mock(TipRepository::class.java)
    private val rejections = mock(TipRejectionRepository::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val memberService = mock(MemberService::class.java)
    private lateinit var server: HttpServer
    private lateinit var worker: TipModerationWorker
    private var requestBody = ""
    private var responseStatus = 200
    private var responseBody = ""

    // AI가 판정하는 사이 일어난 일
    private var duringCall: () -> Unit = {}

    @BeforeTest
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/tips/moderation") { exchange ->
            requestBody = exchange.requestBody.readBytes().decodeToString()
            duringCall()
            val bytes = responseBody.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(responseStatus, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        worker =
            TipModerationWorker(
                tipRepository = tipRepository,
                tipRejectionRepository = rejections,
                aiServiceClient =
                    AiServiceClient(
                        RestClient.builder(),
                        AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "t"),
                    ),
                memberService = memberService,
                notificationService = notificationService,
                transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            )
        given(memberService.findLanguage(1L)).willReturn(MemberLanguage.EN)
        given(rejections.save(any(TipRejection::class.java))).willAnswer { it.getArgument(0) }
    }

    @AfterTest
    fun stop() = server.stop(0)

    private fun newTip() = Tip(memberId = 1L, title = "수건 냄새", body = "식초로 헹군다", source = null, id = 7L)

    /** 운영처럼 판정할 때 읽은 팁과 반영할 때 잠가 읽은 팁은 서로 다른 객체다. */
    private fun moderate(
        current: Tip?,
        judged: Tip = newTip(),
    ) {
        given(
            tipRepository.findDueForModeration(anyInstant(), eq(PageRequest.of(0, 20))),
        ).willReturn(listOf(judged))
        given(tipRepository.findLockedById(7L)).willReturn(current)
        worker.flush()
    }

    @Test
    fun `통과하면 미검증 표시를 남긴 채 게시하고 글쓴이 언어로 알린다`() {
        responseBody = """{"verdict":"APPROVE","reason":null,"categories":[]}"""
        val tip = newTip()

        moderate(tip)

        assertEquals(TipReviewStatus.PUBLISHED, tip.reviewStatus)
        assertTrue(tip.unverified)
        assertEquals(false, tip.operatorPublished)
        assertNull(tip.nextModerationAt)
        assertTrue(requestBody.contains("\"language\":\"en\""))
        assertTrue(requestBody.contains("\"title\":\"수건 냄새\""))
        verify(notificationService).saveNotice(1L, "Mom Is Here", "Your tip is now public.", NotificationKind.AI, "/knowhow/mine")
    }

    @Test
    fun `거절하면 AI가 준 이유로 숨기고 알린다`() {
        responseBody = """{"verdict":"REJECT","reason":"Not a tip.","categories":["NOT_A_TIP"]}"""
        val tip = newTip()

        moderate(tip)

        assertEquals(TipReviewStatus.HIDDEN, tip.reviewStatus)
        assertEquals("Not a tip.", tip.hiddenReason)
        verify(rejections).save(any(TipRejection::class.java))
        verify(notificationService).saveNotice(
            1L,
            "Mom Is Here",
            "Your tip wasn't published. See why in My tips.",
            NotificationKind.AI,
            "/knowhow/mine",
        )
    }

    @Test
    fun `애매하면 검토 대기로 두고 다시 묻지 않는다`() {
        responseBody = """{"verdict":"UNSURE","reason":"We need another look.","categories":[]}"""
        val tip = newTip()

        moderate(tip)

        assertEquals(TipReviewStatus.PENDING, tip.reviewStatus)
        assertNull(tip.hiddenReason)
        assertNull(tip.nextModerationAt)
        verifyNoInteractions(notificationService)
    }

    @Test
    fun `AI 호출이 실패하면 검토 대기로 두고 나중에 다시 묻다가 그만둔다`() {
        responseStatus = 503
        val tip = newTip()

        repeat(53) { moderate(tip) }
        assertEquals(TipReviewStatus.PENDING, tip.reviewStatus)
        assertNotNull(tip.nextModerationAt)

        moderate(tip)
        assertEquals(TipReviewStatus.PENDING, tip.reviewStatus)
        assertNull(tip.nextModerationAt)
        verifyNoInteractions(notificationService)
    }

    @Test
    fun `판정하는 사이 운영자가 먼저 바꾼 상태는 덮어쓰지 않는다`() {
        responseBody = """{"verdict":"APPROVE","reason":null,"categories":[]}"""
        val tip = newTip()
        duringCall = { tip.review(TipReviewStatus.HIDDEN, unverified = null, hiddenReason = "운영자 사유") }

        moderate(tip)

        assertEquals(TipReviewStatus.HIDDEN, tip.reviewStatus)
        assertEquals("운영자 사유", tip.hiddenReason)
        verifyNoInteractions(notificationService)
    }

    @Test
    fun `판정하는 사이 고친 글은 예전 판정으로 게시하지 않고 다시 판정한다`() {
        responseBody = """{"verdict":"APPROVE","reason":null,"categories":[]}"""
        val tip = newTip()
        duringCall = { tip.edit("수건 냄새", "광고로 바꾼 글", null) }

        moderate(tip)

        assertEquals(TipReviewStatus.PENDING, tip.reviewStatus)
        assertNotNull(tip.nextModerationAt)
        verifyNoInteractions(notificationService)
    }

    private fun reportedTip() =
        newTip().apply {
            publishByAi()
            requestRecheck()
        }

    @Test
    fun `최근에 여러 번 거절된 회원의 새 글은 AI에 묻지 않고 운영자에게 남긴다`() {
        responseBody = """{"verdict":"APPROVE","reason":null,"categories":[]}"""
        given(rejections.countByMemberIdAndCreatedAtAfter(eq(1L), anyInstant())).willReturn(4L, 5L)

        val fourth = newTip()
        moderate(fourth)
        assertEquals(TipReviewStatus.PUBLISHED, fourth.reviewStatus)

        requestBody = ""
        val fifth = newTip()
        moderate(fifth)
        assertEquals(TipReviewStatus.PENDING, fifth.reviewStatus)
        assertTrue(fifth.needsOperator)
        assertNull(fifth.nextModerationAt)
        assertEquals("", requestBody)
    }

    @Test
    fun `여러 번 거절된 회원의 글도 신고가 쌓이면 다시 판정해 숨길 수 있다`() {
        responseBody = """{"verdict":"REJECT","reason":"Not a tip.","categories":["NOT_A_TIP"]}"""
        given(rejections.countByMemberIdAndCreatedAtAfter(eq(1L), anyInstant())).willReturn(9L)
        val tip = reportedTip()

        moderate(tip, judged = reportedTip())

        assertEquals(TipReviewStatus.HIDDEN, tip.reviewStatus)
    }

    @Test
    fun `신고로 다시 판정한 팁은 거절될 때만 숨기고 알린다`() {
        responseBody = """{"verdict":"REJECT","reason":"Not a tip.","categories":["NOT_A_TIP"]}"""
        val tip = reportedTip()

        moderate(tip, judged = reportedTip())

        assertEquals(TipReviewStatus.HIDDEN, tip.reviewStatus)
        assertEquals("Not a tip.", tip.hiddenReason)
        verify(rejections).save(any(TipRejection::class.java))
        verify(notificationService).saveNotice(
            1L,
            "Mom Is Here",
            "Your tip wasn't published. See why in My tips.",
            NotificationKind.AI,
            "/knowhow/mine",
        )
    }

    @Test
    fun `신고로 다시 판정한 팁은 통과하거나 애매하거나 AI가 실패하면 알림 없이 게시된 채로 남는다`() {
        listOf("APPROVE", "UNSURE").forEach { verdict ->
            responseBody = """{"verdict":"$verdict","reason":null,"categories":[]}"""
            val tip = reportedTip()
            moderate(tip, judged = reportedTip())
            assertEquals(TipReviewStatus.PUBLISHED, tip.reviewStatus, verdict)
            assertNull(tip.nextModerationAt, verdict)
        }

        responseStatus = 503
        val tip = reportedTip()
        repeat(54) {
            moderate(tip, judged = reportedTip())
            assertEquals(TipReviewStatus.PUBLISHED, tip.reviewStatus)
        }
        assertNull(tip.nextModerationAt)
        verifyNoInteractions(notificationService)
    }

    private fun <T> eq(value: T): T {
        ArgumentMatchers.eq(value)
        return value
    }

    private fun anyInstant(): Instant {
        ArgumentMatchers.any(Instant::class.java)
        return Instant.EPOCH
    }
}
