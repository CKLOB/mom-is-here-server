package com.cklob.momishere.domain.knowhow.family

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class CreateFamilyRecipeReqDto(
    @field:NotNull(message = "kind는 필수입니다.")
    val kind: FamilyRecipeKind,
    @field:NotBlank(message = "title은 필수입니다.")
    @field:Size(max = 200, message = "title은 200자 이하여야 합니다.")
    val title: String,
    @Schema(description = "레시피 설명이나 팁 본문입니다. 팁은 필수입니다.")
    @field:Size(max = 5000, message = "body는 5000자 이하여야 합니다.")
    val body: String = "",
    @Schema(description = "재료 목록입니다. 레시피는 1개 이상이어야 합니다.")
    @field:Size(max = 50, message = "ingredients는 50개 이하여야 합니다.")
    val ingredients: List<@Valid FamilyRecipeIngredientDto> = emptyList(),
    @Schema(description = "조리 단계를 순서대로 담습니다. 레시피는 1개 이상이어야 합니다.")
    @field:Size(max = 50, message = "steps는 50개 이하여야 합니다.")
    val steps: List<
        @NotBlank(message = "조리 단계는 비울 수 없습니다.")
        @Size(max = 500, message = "조리 단계는 500자 이하여야 합니다.")
        String,
    > = emptyList(),
    @Schema(description = "조리 시간입니다. 단위는 분이며 모르면 비웁니다.")
    @field:Min(1, message = "cookMinutes는 1 이상이어야 합니다.")
    @field:Max(1440, message = "cookMinutes는 1440 이하여야 합니다.")
    val cookMinutes: Int? = null,
)

data class FamilyRecipeIngredientDto(
    @field:NotBlank(message = "재료 이름은 필수입니다.")
    @field:Size(max = 50, message = "재료 이름은 50자 이하여야 합니다.")
    val name: String,
    @Schema(description = "분량입니다. 예: 반 모, 1큰술")
    @field:Size(max = 50, message = "분량은 50자 이하여야 합니다.")
    val quantity: String? = null,
)

data class QueryFamilyRecipeReqDto(
    val kind: FamilyRecipeKind? = null,
    @Schema(description = "승인 상태입니다. 비우면 전체를 찾습니다.")
    val status: ApprovalStatus? = null,
    @Schema(description = "제목, 본문, 재료 이름에 들어 있는 문구입니다.")
    @field:Size(max = 100, message = "키워드는 100자 이하여야 합니다.")
    val keyword: String? = null,
)

/** 추천에 쓸 승인된 가족 레시피를 찾는 조건. 다른 도메인이 [FamilyRecipeService.findApprovedFor]로 넘긴다. */
data class FindApprovedFamilyRecipesReqDto(
    val memberId: Long,
    val ingredients: List<String>,
    val limit: Int = 5,
)

data class FamilyRecipeResDto(
    val id: Long,
    val authorMemberId: Long,
    val kind: FamilyRecipeKind,
    val title: String,
    val body: String,
    val ingredients: List<FamilyRecipeIngredientDto>,
    val steps: List<String>,
    val status: ApprovalStatus,
    val reviewedByMemberId: Long?,
    val createdAt: Instant,
    @Schema(description = "조리 시간입니다. 단위는 분이며 적지 않았으면 null입니다.")
    val cookMinutes: Int? = null,
    @Schema(description = "내용 버전입니다. 고칠 때마다 오릅니다. 승인하거나 거절할 때 화면에 보여준 버전을 보냅니다.")
    val version: Int = 1,
)

fun FamilyRecipe.toResDto(
    ingredients: List<FamilyRecipeIngredient>,
    steps: List<FamilyRecipeStep>,
) = FamilyRecipeResDto(
    id = requireNotNull(id),
    authorMemberId = authorMemberId,
    kind = kind,
    title = title,
    body = body,
    ingredients = ingredients.map { FamilyRecipeIngredientDto(name = it.name, quantity = it.quantity) },
    steps = steps.sortedBy { it.stepOrder }.map { it.content },
    status = status,
    reviewedByMemberId = reviewedByMemberId,
    createdAt = createdAt,
    cookMinutes = cookMinutes,
    version = version,
)
