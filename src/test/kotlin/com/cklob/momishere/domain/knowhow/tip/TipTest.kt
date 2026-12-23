package com.cklob.momishere.domain.knowhow.tip

import org.springframework.test.util.ReflectionTestUtils
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TipTest {
    @Test
    fun `새 팁은 검토 전이고 미검증이며 공개되지 않는다`() {
        val tip = tip()

        assertEquals(TipReviewStatus.PENDING, tip.reviewStatus)
        assertTrue(tip.unverified)
        assertFalse(tip.isPublic())
    }

    @Test
    fun `게시 상태가 된 팁만 공개된다`() {
        val tip = tip()

        tip.review(TipReviewStatus.PUBLISHED, unverified = null)
        assertTrue(tip.isPublic())
        assertTrue(tip.unverified)

        tip.review(TipReviewStatus.HIDDEN, unverified = null)
        assertFalse(tip.isPublic())
    }

    @Test
    fun `검토할 때 미검증 표시를 바꿀 수 있다`() {
        val tip = tip()

        tip.review(TipReviewStatus.PUBLISHED, unverified = false)

        assertFalse(tip.unverified)
    }

    @Test
    fun `숨김 처리 시 숨김 사유를 저장하고 다른 상태로 바뀌면 비운다`() {
        val tip = tip()

        tip.review(TipReviewStatus.HIDDEN, unverified = null, hiddenReason = "  홍보성 내용입니다.  ")
        assertEquals("홍보성 내용입니다.", tip.hiddenReason)

        tip.review(TipReviewStatus.PUBLISHED, unverified = false, hiddenReason = "무시되어야 함")
        assertEquals(null, tip.hiddenReason)

        tip.review(TipReviewStatus.HIDDEN, unverified = null, hiddenReason = "   ")
        assertEquals(null, tip.hiddenReason)
    }

    private fun tip() = Tip(memberId = 1, title = "흰옷 얼룩", body = "과탄산소다에 담가 두세요.", source = null)

    private fun pendingTip() = Tip(memberId = 1L, title = "제목", body = "본문", source = null)

    /** 고친 글이 AI 판정을 기다리면 true, 운영자를 기다리면 false다. */
    private fun Tip.waitsForAiAfterEdit(): Boolean {
        edit(title, "$body 고침", source)
        assertEquals(TipReviewStatus.PENDING, reviewStatus)
        return nextModerationAt != null
    }

    @Test
    fun `운영자가 숨긴 팁과 AI가 운영자에게 넘긴 팁은 고쳐도 AI 판정으로 게시하지 않는다`() {
        val hidden = pendingTip().apply { review(TipReviewStatus.HIDDEN, unverified = null, hiddenReason = "광고") }
        val unsure = pendingTip().apply { leaveToOperator() }
        val failed = pendingTip().apply { repeat(54) { postponeModeration(Instant.EPOCH) } }

        listOf(hidden, unsure, failed).forEach { tip ->
            // 두 번 고쳐도 풀리지 않는다
            assertFalse(tip.waitsForAiAfterEdit())
            assertFalse(tip.waitsForAiAfterEdit())
        }
    }

    @Test
    fun `AI가 거절한 적이 있어도 나중에 운영자가 DB에서 직접 숨긴 팁은 고쳐도 운영자를 기다린다`() {
        val tip = pendingTip()
        tip.hideByAi("광고")
        assertTrue(tip.hiddenByAi)
        assertTrue(tip.waitsForAiAfterEdit())
        tip.publishByAi()
        assertFalse(tip.hiddenByAi)

        ReflectionTestUtils.setField(tip, "reviewStatus", TipReviewStatus.HIDDEN)

        assertFalse(tip.waitsForAiAfterEdit())
    }

    @Test
    fun `AI가 세 번 거절한 팁은 고쳐도 운영자를 기다리고, 운영자가 게시하면 다시 AI 판정을 받는다`() {
        val tip = pendingTip()

        tip.hideByAi("광고")
        assertTrue(tip.waitsForAiAfterEdit())
        tip.hideByAi("광고")
        assertTrue(tip.waitsForAiAfterEdit())
        tip.hideByAi("광고")
        assertFalse(tip.waitsForAiAfterEdit())

        tip.review(TipReviewStatus.PUBLISHED, unverified = null)
        assertTrue(tip.waitsForAiAfterEdit())
    }

    @Test
    fun `AI가 하루 내내 실패해도 판정을 포기하지 않는다`() {
        val tip = pendingTip()
        var now = Instant.EPOCH
        while (now < Instant.EPOCH.plusSeconds(36 * 3600)) {
            tip.postponeModeration(now)
            now = requireNotNull(tip.nextModerationAt)
        }
        assertEquals(false, tip.needsOperator)
    }
}
