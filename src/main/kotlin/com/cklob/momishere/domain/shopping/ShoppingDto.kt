package com.cklob.momishere.domain.shopping

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import java.time.Instant

data class CreateShoppingItemReqDto(
    @field:NotBlank(message = "name은 필수입니다.")
    @field:Size(max = 100, message = "name은 100자 이하여야 합니다.")
    val name: String,
    @field:Size(max = 50, message = "quantity는 50자 이하여야 합니다.")
    val quantity: String? = null,
)

data class UpdateShoppingItemReqDto(
    @field:NotBlank(message = "name은 필수입니다.")
    @field:Size(max = 100, message = "name은 100자 이하여야 합니다.")
    val name: String,
    @field:Size(max = 50, message = "quantity는 50자 이하여야 합니다.")
    val quantity: String? = null,
)

data class SetCheckedReqDto(
    val checked: Boolean,
)

data class AddFromRecipeReqDto(
    @field:NotBlank(message = "recipeName은 필수입니다.")
    @field:Size(max = 100, message = "recipeName은 100자 이하여야 합니다.")
    val recipeName: String,
    @field:NotEmpty(message = "ingredients는 1개 이상이어야 합니다.")
    val ingredients: List<String>,
)

data class CreateOwnedItemReqDto(
    @field:NotBlank(message = "name은 필수입니다.")
    @field:Size(max = 100, message = "name은 100자 이하여야 합니다.")
    val name: String,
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
    )

data class OwnedItemResDto(
    val id: Long,
    val name: String,
    val confirmedAt: Instant,
)

fun OwnedItem.toResDto() =
    OwnedItemResDto(
        id = requireNotNull(id),
        name = name,
        confirmedAt = confirmedAt,
    )

data class PantrySuggestionResDto(
    @Schema(description = "보유 여부를 물어볼 재료 이름입니다.")
    val name: String,
    @Schema(description = "사용자에게 표시할 추천 이유입니다.")
    val reason: String,
    @Schema(description = "연관된 레시피 ID입니다. 레시피 ID가 없으면 비어 있습니다.")
    val relatedRecipeId: Long? = null,
)
