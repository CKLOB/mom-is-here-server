package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.global.ai.client.models.IngredientCandidate

/** 실제 비전 모델을 감춘다. 구현은 AI 서비스 `/v1/fridge`를 부른다 (docs/adr/0015, 0005). */
interface IngredientVisionAnalyzer {
    /** 사진에서 보이는 식재료 후보를 추정한다. 신선도·섭취 안전은 판정하지 않는다. 보이는 재료가 없으면 빈 목록, 인식에 실패하면 null이다. */
    fun analyze(
        memberId: Long,
        image: ByteArray,
        language: MemberLanguage = MemberLanguage.KO,
    ): List<IngredientCandidate>?
}
