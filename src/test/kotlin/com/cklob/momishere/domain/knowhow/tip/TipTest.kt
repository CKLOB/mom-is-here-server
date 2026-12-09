package com.cklob.momishere.domain.knowhow.tip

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

    private fun tip() = Tip(memberId = 1, title = "흰옷 얼룩", body = "과탄산소다에 담가 두세요.", source = null)
}
