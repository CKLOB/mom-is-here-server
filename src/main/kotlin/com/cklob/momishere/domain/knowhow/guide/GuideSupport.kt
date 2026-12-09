package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.knowhow.KnowledgeCategory
import com.cklob.momishere.domain.knowhow.KnowledgeResDto
import com.cklob.momishere.domain.routine.RoutineCategory

const val MAX_GUIDE_STEPS = 10

/** life_guide_item.content 길이. */
const val MAX_ITEM_LENGTH = 500

private val LIST_MARKER = Regex("^\\s*(?:[-*•·]|\\d+[.)])\\s*")
private val SUPPLY_LINE = Regex("^준비물\\s*[:：]\\s*(.*)$")
private val SENTENCE_END = Regex("(?<=[.!?])\\s+")

data class GuideItemDraft(
    val kind: GuideItemKind,
    val content: String,
    val knowledgeDocumentId: Long,
)

// ponytail: LLM 없이 본문을 나누기만 한다. LLM 클라이언트가 들어오면 이 함수 대신 생성 결과를 저장한다.

/**
 * 근거 문서 본문에서 준비물과 단계를 뽑는다. `준비물:`로 시작하는 줄은 쉼표로 나눠 준비물로,
 * 나머지 줄은 문장 단위로 나눠 단계로 쓴다. 문서 순서(관련도 순)를 지키고, 같은 항목은 처음 것만 남긴다.
 */
fun composeGuideItems(documents: List<KnowledgeResDto>): List<GuideItemDraft> {
    val supplies = LinkedHashMap<String, GuideItemDraft>()
    val steps = LinkedHashMap<String, GuideItemDraft>()
    for (doc in documents) {
        for (rawLine in doc.body.lines()) {
            val line = rawLine.replace(LIST_MARKER, "").trim()
            val supplyLine = SUPPLY_LINE.find(line)
            val (kind, target, parts) =
                if (supplyLine != null) {
                    Triple(GuideItemKind.SUPPLY, supplies, supplyLine.groupValues[1].split(',', '，'))
                } else {
                    Triple(GuideItemKind.STEP, steps, line.split(SENTENCE_END))
                }
            parts
                .map { it.trim().take(MAX_ITEM_LENGTH) }
                .filter { it.isNotEmpty() }
                .forEach { target.putIfAbsent(it.lowercase(), GuideItemDraft(kind, it, doc.id)) }
        }
    }
    return supplies.values + steps.values.take(MAX_GUIDE_STEPS)
}

fun knowledgeCategoryOf(category: RoutineCategory): KnowledgeCategory? =
    when (category) {
        RoutineCategory.LAUNDRY -> KnowledgeCategory.LAUNDRY
        RoutineCategory.CLEANING -> KnowledgeCategory.CLEANING
        RoutineCategory.RECYCLING, RoutineCategory.OTHER -> null
    }
