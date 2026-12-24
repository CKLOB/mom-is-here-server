package com.cklob.momishere.domain.knowhow.tip

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyCollection
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TipServiceImplTest {
    private val tipRepository = mock(TipRepository::class.java)
    private val tipSaveRepository = mock(TipSaveRepository::class.java)
    private val tipReportRepository = mock(TipReportRepository::class.java)
    private val tipRejectionRepository = mock(TipRejectionRepository::class.java)

    private val notificationService = mock(NotificationService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply { given(findLanguage(anyLong())).willReturn(MemberLanguage.KO) }

    private val service =
        TipServiceImpl(
            tipRepository = tipRepository,
            tipSaveRepository = tipSaveRepository,
            tipReportRepository = tipReportRepository,
            tipRejectionRepository = tipRejectionRepository,
            notificationService = notificationService,
            memberService = memberService,
            tipProperties = TipProperties(operatorMemberIds = setOf(100L)),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
        )

    @Test
    fun `내가 쓴 팁 목록은 검토 상태와 무관하게 최신순으로 반환하고 숨김 사유와 저장 횟수를 포함한다`() {
        val pendingTip = Tip(memberId = 1L, title = "검토 중 팁", body = "본문1", source = null, id = 30L)
        val publishedTip =
            Tip(memberId = 1L, title = "게시 팁", body = "본문2", source = "책", id = 20L).apply {
                review(TipReviewStatus.PUBLISHED, unverified = false)
            }
        val hiddenTip =
            Tip(memberId = 1L, title = "숨김 팁", body = "본문3", source = null, id = 10L).apply {
                review(TipReviewStatus.HIDDEN, unverified = null, hiddenReason = "홍보성 내용입니다.")
            }
        val pageable = PageRequest.of(0, 20)
        given(tipRepository.findByMemberIdOrderByIdDesc(1L, pageable)).willReturn(
            PageImpl(listOf(pendingTip, publishedTip, hiddenTip), pageable, 3),
        )
        given(tipSaveRepository.countByTipIdsExcludingMember(listOf(30L, 20L, 10L), 1L)).willReturn(
            listOf(saveCount(20L, 5L)),
        )

        val page = service.queryMine(QueryMyTipCommand(memberId = 1L, reqDto = PageReqDto(page = 0, size = 20)))

        assertEquals(3, page.totalElements)
        assertEquals(listOf(30L, 20L, 10L), page.content.map { it.id })

        assertEquals(TipReviewStatus.PENDING, page.content[0].reviewStatus)
        assertNull(page.content[0].hiddenReason)
        assertEquals(0L, page.content[0].savedCount)

        assertEquals(TipReviewStatus.PUBLISHED, page.content[1].reviewStatus)
        assertNull(page.content[1].hiddenReason)
        assertEquals(5L, page.content[1].savedCount)

        assertEquals(TipReviewStatus.HIDDEN, page.content[2].reviewStatus)
        assertEquals("홍보성 내용입니다.", page.content[2].hiddenReason)
        assertEquals(0L, page.content[2].savedCount)
    }

    @Test
    fun `제목으로 찾을 때 공백을 빼고 특수 문자는 글자 그대로 찾는다`() {
        val tip = Tip(memberId = 2L, title = "면 100% 빨래", body = "본문", source = null, id = 20L)
        given(tipRepository.findAllByTitle(TipReviewStatus.PUBLISHED, "%면100\\%%", PageRequest.of(0, 50))).willReturn(listOf(tip))

        assertEquals(listOf(20L), service.findPublicByTitle("면 100%").map { it.id })
        assertEquals(emptyList(), service.findPublicByTitle(" "))
    }

    @Test
    fun `내가 쓴 팁이 없으면 저장 횟수 집계 쿼리를 호출하지 않는다`() {
        val pageable = PageRequest.of(0, 20)
        given(tipRepository.findByMemberIdOrderByIdDesc(1L, pageable)).willReturn(PageImpl(emptyList(), pageable, 0))

        val page = service.queryMine(QueryMyTipCommand(memberId = 1L, reqDto = PageReqDto()))

        assertEquals(0, page.totalElements)
        verify(tipSaveRepository, never()).countByTipIdsExcludingMember(anyCollection(), anyLong())
    }

    @Test
    fun `본인이 작성한 팁을 삭제하면 저장·신고 기록과 함께 지운다`() {
        val tip = Tip(memberId = 1L, title = "내 팁", body = "본문", source = null, id = 15L)
        given(tipRepository.findByIdAndMemberId(15L, 1L)).willReturn(tip)

        service.delete(TipMemberReqDto(tipId = 15L, memberId = 1L))

        verify(tipSaveRepository).deleteAllByTipId(15L)
        verify(tipReportRepository).deleteAllByTipId(15L)
        verify(tipRepository).delete(tip)
    }

    @Test
    fun `운영자가 숨겼거나 운영자를 기다리던 팁을 지우면 거절로 센다`() {
        fun deleteAfter(change: Tip.() -> Unit) {
            val tip = Tip(memberId = 1L, title = "내 팁", body = "본문", source = null, id = 15L).apply(change)
            given(tipRepository.findByIdAndMemberId(15L, 1L)).willReturn(tip)
            service.delete(TipMemberReqDto(tipId = 15L, memberId = 1L))
        }

        deleteAfter { }
        deleteAfter { publishByAi() }
        deleteAfter { hideByAi("광고") }
        verifyNoInteractions(tipRejectionRepository)

        deleteAfter { review(TipReviewStatus.HIDDEN, unverified = null) }
        deleteAfter { leaveToOperator() }
        assertEquals(2, mockingDetails(tipRejectionRepository).invocations.count { it.method.name == "save" })
    }

    @Test
    fun `존재하지 않거나 다른 회원의 팁을 삭제하려 하면 404다`() {
        given(tipRepository.findByIdAndMemberId(99L, 1L)).willReturn(null)

        val ex =
            assertFailsWith<ExpectedException> {
                service.delete(TipMemberReqDto(tipId = 99L, memberId = 1L))
            }

        assertEquals(HttpStatus.NOT_FOUND, ex.status)
        verify(tipSaveRepository, never()).deleteAllByTipId(anyLong())
        verify(tipReportRepository, never()).deleteAllByTipId(anyLong())
        verify(tipRepository, never()).delete(anyTip())
    }

    @Test
    fun `운영자 검토에서 숨김 사유를 함께 저장하고 응답에 포함한다`() {
        val tip = Tip(memberId = 2L, title = "제목", body = "본문", source = null, id = 7L)
        given(tipRepository.findLockedById(7L)).willReturn(tip)

        val res =
            service.review(
                ReviewTipCommand(
                    tipId = 7L,
                    reqDto = ReviewTipReqDto(status = TipReviewStatus.HIDDEN, hiddenReason = "개인정보 포함"),
                ),
            )

        assertEquals(TipReviewStatus.HIDDEN, res.reviewStatus)
        assertEquals("개인정보 포함", res.hiddenReason)
        assertNull(tip.nextModerationAt)
        verify(notificationService).saveNotice(
            2L,
            "엄빠",
            "팁을 공개하지 않았어요. 내가 쓴 팁에서 이유를 확인해 주세요.",
            NotificationKind.AI,
            "/knowhow/mine",
        )
    }

    @Test
    fun `AI가 숨긴 팁을 고치면 검토 대기로 돌아가 다시 판정을 기다린다`() {
        val tip = Tip(memberId = 1L, title = "제목", body = "본문", source = null, id = 7L)
        tip.hideByAi("홍보성 내용")
        given(tipRepository.findLockedById(7L)).willReturn(tip)

        val res = service.update(UpdateTipCommand(7L, 1L, CreateTipReqDto(title = " 새 제목 ", body = "새 본문", source = " ")))

        assertEquals("새 제목", res.title)
        assertEquals(TipReviewStatus.PENDING, res.reviewStatus)
        assertEquals(true, res.unverified)
        assertNull(res.hiddenReason)
        assertNull(res.source)
        assertNotNull(tip.nextModerationAt)
    }

    @Test
    fun `바뀐 내용 없이 다시 보낸 팁은 숨긴 상태로 남고 다시 판정하지 않는다`() {
        val tip = Tip(memberId = 1L, title = "제목", body = "본문", source = null, id = 7L)
        tip.review(TipReviewStatus.HIDDEN, unverified = null, hiddenReason = "홍보성 내용")
        given(tipRepository.findLockedById(7L)).willReturn(tip)

        val res = service.update(UpdateTipCommand(7L, 1L, CreateTipReqDto(title = "제목 ", body = "본문")))

        assertEquals(TipReviewStatus.HIDDEN, res.reviewStatus)
        assertNull(tip.nextModerationAt)
    }

    @Test
    fun `남의 팁은 고칠 수 없고 개인정보가 있으면 거절한다`() {
        val tip = Tip(memberId = 2L, title = "제목", body = "본문", source = null, id = 7L)
        given(tipRepository.findLockedById(7L)).willReturn(tip)

        fun statusOf(body: String) =
            assertFailsWith<ExpectedException> {
                service.update(UpdateTipCommand(7L, 1L, CreateTipReqDto(title = "제목", body = body)))
            }.status

        assertEquals(HttpStatus.NOT_FOUND, statusOf("새 본문"))
        assertEquals(HttpStatus.BAD_REQUEST, statusOf("010-1234-5678로 연락 주세요"))
        assertEquals("본문", tip.body)
    }

    @Test
    fun `출처에 있는 개인정보도 쓰기와 고치기에서 거절한다`() {
        val tip = Tip(memberId = 1L, title = "제목", body = "본문", source = null, id = 7L)
        given(tipRepository.findLockedById(7L)).willReturn(tip)
        val reqDto = CreateTipReqDto(title = "제목", body = "본문", source = "옆집 010-1234-5678")

        listOf(
            { service.create(CreateTipCommand(1L, reqDto)) },
            { service.update(UpdateTipCommand(7L, 1L, reqDto)) },
        ).forEach { assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { it() }.status) }

        verify(tipRepository, never()).save(anyTip())
        assertNull(tip.source)
    }

    @Test
    fun `신고가 세 건 쌓이면 AI가 게시한 팁을 게시한 채로 다시 판정하고 운영자에게 알린다`() {
        val tip = publishedTip(byOperator = false)

        report(tip, reportCount = 2)
        assertNull(tip.nextModerationAt)
        verifyNoInteractions(notificationService)

        report(tip, reportCount = 3)
        assertEquals(TipReviewStatus.PUBLISHED, tip.reviewStatus)
        assertEquals(true, tip.rechecking)
        assertNotNull(tip.nextModerationAt)
        verify(notificationService).saveNotice(100L, "엄빠", "신고가 3건 쌓인 팁을 확인해 주세요. (팁 번호 7)", NotificationKind.AI, null)
    }

    @Test
    fun `운영자가 게시한 팁은 신고가 쌓여도 내리지 않고 운영자에게만 알린다`() {
        val tip = publishedTip(byOperator = true)

        report(tip, reportCount = 3)

        assertEquals(TipReviewStatus.PUBLISHED, tip.reviewStatus)
        assertNull(tip.nextModerationAt)
        verify(notificationService).saveNotice(100L, "엄빠", "신고가 3건 쌓인 팁을 확인해 주세요. (팁 번호 7)", NotificationKind.AI, null)
    }

    @Test
    fun `글쓴이가 자기 팁을 신고해도 다시 판정하지 않는다`() {
        val tip = publishedTip(byOperator = false)

        report(tip, reportCount = 3, reporterId = tip.memberId)

        assertNull(tip.nextModerationAt)
        verifyNoInteractions(notificationService)
    }

    private fun publishedTip(byOperator: Boolean) =
        Tip(memberId = 2L, title = "제목", body = "본문", source = null, id = 7L).apply {
            if (byOperator) review(TipReviewStatus.PUBLISHED, unverified = null) else publishByAi()
        }

    private fun report(
        tip: Tip,
        reportCount: Long,
        reporterId: Long = 9L,
    ) {
        given(tipRepository.findLockedById(7L)).willReturn(tip)
        given(tipReportRepository.save(any(TipReport::class.java)))
            .willReturn(TipReport(tipId = 7L, memberId = reporterId, reason = "광고", id = 1L))
        given(tipReportRepository.countByTipIdAndMemberIdNot(7L, 2L)).willReturn(reportCount)
        service.report(ReportTipCommand(tipId = 7L, memberId = reporterId, reason = "광고"))
    }

    private fun saveCount(
        tipId: Long,
        count: Long,
    ): TipSaveCountProjection =
        object : TipSaveCountProjection {
            override val tipId: Long = tipId
            override val saveCount: Long = count
        }

    private fun anyTip(): Tip {
        any(Tip::class.java)
        return Tip(memberId = 0L, title = "", body = "", source = null)
    }
}
