package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.auth.MemberLanguage

/** 실제 비전 모델을 감춘다. 구현은 AI 서비스 `/v1/fridge`를 부른다 (docs/adr/0015, 0005). */
interface IngredientVisionAnalyzer {
    /** 사진에서 보이는 식재료 후보 이름을 추정한다. 신선도·섭취 안전은 판정하지 않는다. 인식할 수 없으면 빈 목록이다. */
    fun analyze(
        memberId: Long,
        image: ByteArray,
        language: MemberLanguage = MemberLanguage.KO,
    ): List<String>
}
