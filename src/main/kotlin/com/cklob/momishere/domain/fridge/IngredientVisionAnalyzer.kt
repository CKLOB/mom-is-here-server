package com.cklob.momishere.domain.fridge

/** 실제 비전 모델을 감춘다. 교체는 이 인터페이스의 새 구현을 빈으로 등록하는 것으로 끝난다 (docs/adr/0005). */
interface IngredientVisionAnalyzer {
    /** 사진에서 보이는 식재료 후보 이름을 추정한다. 신선도·섭취 안전은 판정하지 않는다. */
    fun analyze(image: ByteArray): List<String>
}
