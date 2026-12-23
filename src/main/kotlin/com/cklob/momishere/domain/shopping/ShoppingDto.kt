package com.cklob.momishere.domain.shopping

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import java.time.Instant
import java.time.LocalDate

data class CreateShoppingItemReqDto(
    @field:NotBlank(message = "name은 필수입니다.")
    @field:Size(max = 100, message = "name은 100자 이하여야 합니다.")
    val name: String,
    @field:Size(max = 50, message = "quantity는 50자 이하여야 합니다.")
    val quantity: String? = null,
    @Schema(description = "식재료(FOOD)인지 생활용품(HOUSEHOLD)인지입니다. 비우면 서버가 이름으로 짐작합니다.")
    val category: ItemCategory? = null,
)

data class UpdateShoppingItemReqDto(
    @field:NotBlank(message = "name은 필수입니다.")
    @field:Size(max = 100, message = "name은 100자 이하여야 합니다.")
    val name: String,
    @field:Size(max = 50, message = "quantity는 50자 이하여야 합니다.")
    val quantity: String? = null,
    @Schema(description = "식재료(FOOD)인지 생활용품(HOUSEHOLD)인지입니다. 비우면 지금 값을 유지합니다.")
    val category: ItemCategory? = null,
)

data class SetCheckedReqDto(
    val checked: Boolean,
)

data class AddFromRecipeReqDto(
    @field:NotBlank(message = "recipeName은 필수입니다.")
    @field:Size(max = 100, message = "recipeName은 100자 이하여야 합니다.")
    val recipeName: String,
    @field:NotEmpty(message = "ingredients는 1개 이상이어야 합니다.")
    @field:Size(max = 100, message = "ingredients는 100개 이하여야 합니다.")
    val ingredients: List<String>,
)

data class CreateOwnedItemReqDto(
    @field:NotBlank(message = "name은 필수입니다.")
    @field:Size(max = 100, message = "name은 100자 이하여야 합니다.")
    val name: String,
    @Schema(description = "유통기한(yyyy-MM-dd)입니다. 모르면 비워 둡니다. 적으면 전날과 당일 저녁에 알립니다.")
    val expiresOn: LocalDate? = null,
    @Schema(description = "분량입니다. 예: 반 모, 2개")
    @field:Size(max = 50, message = "quantity는 50자 이하여야 합니다.")
    val quantity: String? = null,
    @Schema(description = "식재료(FOOD)인지 생활용품(HOUSEHOLD)인지입니다. 비우면 서버가 이름으로 짐작합니다.")
    val category: ItemCategory? = null,
)

data class UpdateOwnedItemExpiryReqDto(
    @Schema(description = "유통기한(yyyy-MM-dd)입니다. null이면 지웁니다.")
    val expiresOn: LocalDate?,
)

data class ShoppingItemResDto(
    val id: Long,
    val name: String,
    val quantity: String?,
    val checked: Boolean,
    val source: ItemSource,
    val sourceName: String?,
    val searchUrl: String,
    val createdAt: Instant,
    @Schema(description = "정하지 않은 항목은 서버가 이름으로 짐작한 값입니다. 샀다고 표시하면 FOOD만 보유 물품으로 옮깁니다.")
    val category: ItemCategory,
)

fun ShoppingItem.toResDto() =
    ShoppingItemResDto(
        id = requireNotNull(id),
        name = name,
        quantity = quantity,
        checked = checked,
        source = source,
        sourceName = sourceName,
        searchUrl = productSearchUrl(name),
        createdAt = createdAt,
        category = resolvedCategory(),
    )

data class OwnedItemResDto(
    val id: Long,
    val name: String,
    val confirmedAt: Instant,
    val expiresOn: LocalDate? = null,
    val quantity: String? = null,
    @Schema(description = "요리 추천에는 FOOD만 씁니다. 정하지 않은 물품은 서버가 이름으로 짐작한 값입니다.")
    val category: ItemCategory,
)

fun OwnedItem.toResDto() =
    OwnedItemResDto(
        id = requireNotNull(id),
        name = name,
        confirmedAt = confirmedAt,
        expiresOn = expiresOn,
        quantity = quantity,
        category = category ?: guessItemCategory(name),
    )

data class PurchaseResDto(
    val name: String,
    val purchasedAt: Instant,
)

data class PantrySuggestionResDto(
    @Schema(description = "보유 여부를 물어볼 재료 이름입니다.")
    val name: String,
    @Schema(description = "사용자에게 표시할 추천 이유입니다.")
    val reason: String,
    @Schema(description = "연관된 레시피 ID입니다. 레시피 ID가 없으면 비어 있습니다.")
    val relatedRecipeId: Long? = null,
)
