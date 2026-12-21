package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.global.ai.client.models.GuideDone
import com.cklob.momishere.global.ai.client.models.GuideRequest

/** life_guide_item.content 길이. */
const val MAX_ITEM_LENGTH = 500

data class GuideItemDraft(
    val kind: GuideItemKind,
    val content: String,
)

fun AiStyle.toGuideStyle(): GuideRequest.Style =
    when (this) {
        AiStyle.GENTLE -> GuideRequest.Style.GENTLE
        AiStyle.METICULOUS -> GuideRequest.Style.THOROUGH
        AiStyle.CHEERFUL -> GuideRequest.Style.CHEERFUL
        AiStyle.PRACTICAL -> GuideRequest.Style.PRACTICAL
    }

/** AI가 만든 준비물·단계·체크리스트를 저장 순서(준비물, 단계, 체크리스트)로 펼친다. 빈 항목은 버리고 길이를 자른다. */
fun GuideDone.toItemDrafts(): List<GuideItemDraft> =
    listOf(
        GuideItemKind.SUPPLY to supplies,
        GuideItemKind.STEP to steps,
        GuideItemKind.CHECKLIST to checklist,
    ).flatMap { (kind, texts) ->
        texts.map { it.trim().take(MAX_ITEM_LENGTH) }.filter { it.isNotEmpty() }.map { GuideItemDraft(kind, it) }
    }
