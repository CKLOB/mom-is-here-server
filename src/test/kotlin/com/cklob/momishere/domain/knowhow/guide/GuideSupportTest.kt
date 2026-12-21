package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.global.ai.client.models.GuideDone
import com.cklob.momishere.global.ai.client.models.GuideRequest
import kotlin.test.Test
import kotlin.test.assertEquals

class GuideSupportTest {
    private fun done(
        supplies: List<String> = emptyList(),
        steps: List<String> = emptyList(),
        checklist: List<String> = emptyList(),
    ) = GuideDone(supplies = supplies, steps = steps, checklist = checklist, sources = emptyList(), taskCandidates = emptyList())

    @Test
    fun `준비물, 단계, 체크리스트 순서로 펼친다`() {
        val drafts = done(supplies = listOf("세제"), steps = listOf("물을 받는다.", "세제를 푼다."), checklist = listOf("얼룩 확인")).toItemDrafts()

        assertEquals(
            listOf(
                GuideItemDraft(GuideItemKind.SUPPLY, "세제"),
                GuideItemDraft(GuideItemKind.STEP, "물을 받는다."),
                GuideItemDraft(GuideItemKind.STEP, "세제를 푼다."),
                GuideItemDraft(GuideItemKind.CHECKLIST, "얼룩 확인"),
            ),
            drafts,
        )
    }

    @Test
    fun `빈 항목은 버리고 긴 항목은 자른다`() {
        val drafts = done(supplies = listOf("  ", " 장갑 "), steps = listOf("가".repeat(MAX_ITEM_LENGTH + 10))).toItemDrafts()

        assertEquals(GuideItemDraft(GuideItemKind.SUPPLY, "장갑"), drafts[0])
        assertEquals(MAX_ITEM_LENGTH, drafts[1].content.length)
        assertEquals(2, drafts.size)
    }

    @Test
    fun `구조화에 실패해 목록이 모두 비면 항목이 없다`() {
        assertEquals(emptyList(), done().toItemDrafts())
    }

    @Test
    fun `AI 스타일을 가이드 스타일로 바꾼다`() {
        assertEquals(GuideRequest.Style.GENTLE, AiStyle.GENTLE.toGuideStyle())
        assertEquals(GuideRequest.Style.THOROUGH, AiStyle.METICULOUS.toGuideStyle())
    }
}
