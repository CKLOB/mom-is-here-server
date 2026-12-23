package com.cklob.momishere.domain.shopping

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "장보기")
@RestController
@RequestMapping("/v1/shopping")
class ShoppingController(
    private val shoppingService: ShoppingService,
) {
    @Operation(summary = "장보기 목록 조회")
    @GetMapping("/items")
    fun listItems(
        @AuthenticationPrincipal memberId: Long,
    ): List<ShoppingItemResDto> = shoppingService.listItems(memberId)

    @Operation(summary = "항목 추가")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/items")
    fun addItem(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreateShoppingItemReqDto,
    ): ShoppingItemResDto = shoppingService.addItem(memberId, reqDto)

    @Operation(summary = "항목 수정")
    @PutMapping("/items/{itemId}")
    fun updateItem(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable itemId: Long,
        @Valid @RequestBody reqDto: UpdateShoppingItemReqDto,
    ): ShoppingItemResDto = shoppingService.updateItem(memberId, itemId, reqDto)

    @Operation(summary = "항목 체크", description = "장을 봤는지 체크합니다. 체크하면 구매를 기록하고 식재료(FOOD)는 보유 물품으로 옮깁니다. 하루 안에 풀면 둘 다 되돌립니다.")
    @PatchMapping("/items/{itemId}/check")
    fun setChecked(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable itemId: Long,
        @Valid @RequestBody reqDto: SetCheckedReqDto,
    ): ShoppingItemResDto = shoppingService.setChecked(memberId, itemId, reqDto.checked)

    @Operation(summary = "항목 삭제")
    @DeleteMapping("/items/{itemId}")
    fun deleteItem(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable itemId: Long,
    ): ResponseEntity<Void> {
        shoppingService.deleteItem(memberId, itemId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "레시피에서 부족한 재료 담기",
        description = "보유 물품과 이미 담긴 항목을 뺀 나머지 재료만 새로 담습니다.",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/items/from-recipe")
    fun addFromRecipe(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: AddFromRecipeReqDto,
    ): List<ShoppingItemResDto> = shoppingService.addFromRecipe(memberId, reqDto)

    @Operation(summary = "보유 물품 목록 조회")
    @GetMapping("/owned-items")
    fun listOwnedItems(
        @AuthenticationPrincipal memberId: Long,
    ): List<OwnedItemResDto> = shoppingService.listOwnedItems(memberId)

    @Operation(summary = "보유 물품 확인", description = "집에 있다고 확인한 물품을 추가합니다. 같은 이름이 있으면 새로 만들지 않고 보낸 값만 바꿉니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/owned-items")
    fun addOwnedItem(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreateOwnedItemReqDto,
    ): OwnedItemResDto = shoppingService.addOwnedItem(memberId, reqDto)

    @Operation(summary = "보유 물품 유통기한 저장", description = "적으면 전날과 당일 저녁에 알립니다. null이면 지웁니다.")
    @PutMapping("/owned-items/{ownedItemId}/expiry")
    fun updateOwnedItemExpiry(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable ownedItemId: Long,
        @RequestBody reqDto: UpdateOwnedItemExpiryReqDto,
    ): OwnedItemResDto = shoppingService.updateOwnedItemExpiry(memberId, ownedItemId, reqDto.expiresOn)

    @Operation(summary = "보유 물품 삭제", description = "다 써서 더는 보유하지 않는 물품을 지웁니다.")
    @DeleteMapping("/owned-items/{ownedItemId}")
    fun deleteOwnedItem(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable ownedItemId: Long,
    ): ResponseEntity<Void> {
        shoppingService.deleteOwnedItem(memberId, ownedItemId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "재료 보유 확인 후보 조회",
        description = "레시피에서 담은 미구매 재료와 과거 구매 후 시간이 지난 재료 중 보유 확인이 안 된 항목을 내려줍니다.",
    )
    @GetMapping("/pantry-suggestions")
    fun listPantrySuggestions(
        @AuthenticationPrincipal memberId: Long,
    ): List<PantrySuggestionResDto> = shoppingService.listPantrySuggestions(memberId)
}
