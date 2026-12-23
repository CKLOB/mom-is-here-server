package com.cklob.momishere.domain.fridge

interface FridgeService {
    /** 사진을 분석해 재료 후보를 만든다. 인식이 비거나 실패해도 스캔은 만들어진다(이후 수동 입력). */
    fun createScan(
        memberId: Long,
        image: ByteArray,
    ): FridgeScanResDto

    fun getScan(
        memberId: Long,
        scanId: Long,
    ): FridgeScanResDto

    /** 재료 후보를 확인·수정한 결과로 통째로 바꾼다. 이름이 같은 재료의 분량은 남기고 불확실 표시는 푼다. */
    fun updateScanIngredients(
        memberId: Long,
        scanId: Long,
        ingredients: List<String>,
    ): FridgeScanResDto

    /** 사진 없이 재료만으로도 쓸 수 있다. 승인된 가족 레시피(KNW-03)를 먼저 주고, 남는 자리는 공통 요리 지식(KNW-01)으로 채운다. [excludeTitles]의 요리와 [maxCookMinutes]를 넘거나 시간을 모르는 요리는 뺀다. */
    fun recommend(
        memberId: Long,
        ingredients: List<String>,
        excludeTitles: List<String> = emptyList(),
        maxCookMinutes: Int? = null,
    ): List<RecipeRecommendationResDto>
}
