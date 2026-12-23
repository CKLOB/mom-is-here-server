package com.cklob.momishere.domain.fridge

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@Tag(name = "냉장고 요리 추천")
@RestController
@RequestMapping("/v1/fridge")
class FridgeController(
    private val fridgeService: FridgeService,
) {
    @Operation(
        summary = "냉장고 사진 분석",
        description = "보이는 식재료 후보를 추정합니다. 사진은 저장하지 않습니다. 인식이 비거나 실패해도(recognitionFailed) 스캔은 만들어지며, 재료는 나중에 직접 입력할 수 있습니다.",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/scans", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun createScan(
        @AuthenticationPrincipal memberId: Long,
        @RequestParam("image") image: MultipartFile,
    ): FridgeScanResDto = fridgeService.createScan(memberId, image.bytes)

    @Operation(summary = "스캔 조회")
    @GetMapping("/scans/{scanId}")
    fun getScan(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable scanId: Long,
    ): FridgeScanResDto = fridgeService.getScan(memberId, scanId)

    @Operation(summary = "재료 후보 확인·수정", description = "현재 재료 목록을 통째로 바꿉니다. 이름이 같은 재료의 분량은 남고 불확실 표시는 풀립니다. 사진 없이 직접 입력할 때도 씁니다.")
    @PutMapping("/scans/{scanId}/ingredients")
    fun updateIngredients(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable scanId: Long,
        @Valid @RequestBody reqDto: UpdateFridgeScanIngredientsReqDto,
    ): FridgeScanResDto = fridgeService.updateScanIngredients(memberId, scanId, reqDto.ingredients)

    @Operation(
        summary = "요리 추천",
        description =
            "확인한 재료로 만들 요리와 부족한 재료, 조리 단계를 AI 서비스에서 받습니다. 가족 레시피를 먼저 줍니다. 사진 없이 수동으로 입력한 재료로도 쓸 수 있습니다. " +
                "입력한 것이 모두 음식 재료가 아니면 422이고 message는 회원 언어로 쓴 안내입니다. AI 서비스를 쓸 수 없으면 503입니다.",
    )
    @PostMapping("/recommendations")
    fun recommend(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: RecommendRecipeReqDto,
    ): List<RecipeRecommendationResDto> = fridgeService.recommend(memberId, reqDto.ingredients, reqDto.excludeTitles, reqDto.maxCookMinutes)
}
