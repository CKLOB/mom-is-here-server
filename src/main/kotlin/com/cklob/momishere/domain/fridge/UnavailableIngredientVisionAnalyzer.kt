package com.cklob.momishere.domain.fridge

import org.springframework.stereotype.Component

/**
 * 실제 비전 모델 자격 증명이 없는 동안 쓰는 기본 구현. 항상 빈 목록을 돌려준다.
 * 사용자는 PUT /v1/fridge/scans/{scanId}/ingredients로 재료를 직접 입력할 수 있어 기능이 막히지 않는다.
 * 자격 증명이 준비되면 IngredientVisionAnalyzer 구현을 추가하고 이 빈을 대체한다 (docs/adr/0005-fridge-vision-model.md).
 */
@Component
class UnavailableIngredientVisionAnalyzer : IngredientVisionAnalyzer {
    override fun analyze(image: ByteArray): List<String> = emptyList()
}
