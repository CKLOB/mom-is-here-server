package com.cklob.momishere.domain.knowhow.tip

import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyCollection
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class TipServiceImplTest {
    private val tipRepository = mock(TipRepository::class.java)
    private val tipSaveRepository = mock(TipSaveRepository::class.java)
    private val tipReportRepository = mock(TipReportRepository::class.java)

    private val service = TipServiceImpl(tipRepository, tipSaveRepository, tipReportRepository)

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
        given(tipRepository.findById(7L)).willReturn(Optional.of(tip))

        val res =
            service.review(
                ReviewTipCommand(
                    tipId = 7L,
                    reqDto = ReviewTipReqDto(status = TipReviewStatus.HIDDEN, hiddenReason = "개인정보 포함"),
                ),
            )

        assertEquals(TipReviewStatus.HIDDEN, res.reviewStatus)
        assertEquals("개인정보 포함", res.hiddenReason)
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
