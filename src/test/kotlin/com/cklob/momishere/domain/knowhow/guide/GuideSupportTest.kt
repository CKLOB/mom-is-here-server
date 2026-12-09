package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.knowhow.KnowledgeCategory
import com.cklob.momishere.domain.knowhow.KnowledgeResDto
import com.cklob.momishere.domain.routine.RoutineCategory
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class GuideSupportTest {
    private fun doc(
        id: Long,
        body: String,
    ) = KnowledgeResDto(
        id = id,
        category = KnowledgeCategory.LAUNDRY,
        title = "문서$id",
        body = body,
        sourceName = "출처",
        sourceUrl = "https://example.com/$id",
        lastVerifiedAt = LocalDate.of(2026, 1, 1),
    )

    @Test
    fun `준비물 줄은 쉼표로 나눠 준비물로, 나머지 줄은 단계로 만든다`() {
        val items = composeGuideItems(listOf(doc(1, "준비물: 세제, 섬유유연제\n1. 색깔별로 나눈다.\n2. 세제를 넣는다.")))

        assertEquals(
            listOf(
                GuideItemDraft(GuideItemKind.SUPPLY, "세제", 1),
                GuideItemDraft(GuideItemKind.SUPPLY, "섬유유연제", 1),
                GuideItemDraft(GuideItemKind.STEP, "색깔별로 나눈다.", 1),
                GuideItemDraft(GuideItemKind.STEP, "세제를 넣는다.", 1),
            ),
            items,
        )
    }

    @Test
    fun `한 문단 본문은 문장 단위로 단계를 나눈다`() {
        val items = composeGuideItems(listOf(doc(1, "찬물에 담근다. 30분 뒤 헹군다!  그늘에 말린다")))

        assertEquals(listOf("찬물에 담근다.", "30분 뒤 헹군다!", "그늘에 말린다"), items.map { it.content })
    }

    @Test
    fun `목록 기호와 번호를 떼어 낸다`() {
        val items = composeGuideItems(listOf(doc(1, "- 먼지를 턴다\n• 물걸레질한다\n3) 환기한다")))

        assertEquals(listOf("먼지를 턴다", "물걸레질한다", "환기한다"), items.map { it.content })
    }

    @Test
    fun `여러 문서에 같은 항목이 있으면 처음 문서의 것만 남긴다`() {
        val items =
            composeGuideItems(
                listOf(
                    doc(1, "준비물: 세제\n세탁기를 돌린다."),
                    doc(2, "준비물: 세제, 빨래망\n세탁기를 돌린다.\n건조대에 넌다."),
                ),
            )

        assertEquals(
            listOf(
                GuideItemDraft(GuideItemKind.SUPPLY, "세제", 1),
                GuideItemDraft(GuideItemKind.SUPPLY, "빨래망", 2),
                GuideItemDraft(GuideItemKind.STEP, "세탁기를 돌린다.", 1),
                GuideItemDraft(GuideItemKind.STEP, "건조대에 넌다.", 2),
            ),
            items,
        )
    }

    @Test
    fun `단계는 최대 개수까지만 만든다`() {
        val body = (1..20).joinToString("\n") { "단계 $it 을 한다" }

        val steps = composeGuideItems(listOf(doc(1, body))).filter { it.kind == GuideItemKind.STEP }

        assertEquals(MAX_GUIDE_STEPS, steps.size)
        assertEquals("단계 1 을 한다", steps.first().content)
    }

    @Test
    fun `긴 항목은 저장 길이에 맞춰 자른다`() {
        val items = composeGuideItems(listOf(doc(1, "가".repeat(600))))

        assertEquals(MAX_ITEM_LENGTH, items.single().content.length)
    }

    @Test
    fun `빈 줄과 빈 준비물은 뺀다`() {
        val items = composeGuideItems(listOf(doc(1, "준비물: , 장갑 ,\n\n   \n닦는다")))

        assertEquals(
            listOf(GuideItemDraft(GuideItemKind.SUPPLY, "장갑", 1), GuideItemDraft(GuideItemKind.STEP, "닦는다", 1)),
            items,
        )
    }

    @Test
    fun `루틴 분류는 같은 이름의 지식 분류로, 대응이 없으면 전체 분류로 찾는다`() {
        assertEquals(KnowledgeCategory.LAUNDRY, knowledgeCategoryOf(RoutineCategory.LAUNDRY))
        assertEquals(KnowledgeCategory.CLEANING, knowledgeCategoryOf(RoutineCategory.CLEANING))
        assertEquals(null, knowledgeCategoryOf(RoutineCategory.RECYCLING))
        assertEquals(null, knowledgeCategoryOf(RoutineCategory.OTHER))
    }
}
