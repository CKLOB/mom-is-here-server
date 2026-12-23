package com.cklob.momishere.domain.shopping

import java.time.LocalDate

interface ShoppingService {
    fun listItems(memberId: Long): List<ShoppingItemResDto>

    fun addItem(
        memberId: Long,
        reqDto: CreateShoppingItemReqDto,
    ): ShoppingItemResDto

    fun updateItem(
        memberId: Long,
        itemId: Long,
        reqDto: UpdateShoppingItemReqDto,
    ): ShoppingItemResDto

    /**
     * 샀다고 표시하면 구매를 기록하고 식재료는 보유 물품으로 옮긴다. 같은 이름이 있으면 확인 시각만 새로 고친다.
     * 하루 안에 풀면 구매 기록과 그때 생긴 보유 물품을 되돌리고, 그 뒤에 풀면 둘 다 남긴다.
     */
    fun setChecked(
        memberId: Long,
        itemId: Long,
        checked: Boolean,
    ): ShoppingItemResDto

    fun deleteItem(
        memberId: Long,
        itemId: Long,
    )

    /** 보유 물품과 이미 담긴(체크 안 한) 항목을 뺀 나머지 재료만 새로 담는다. */
    fun addFromRecipe(
        memberId: Long,
        reqDto: AddFromRecipeReqDto,
    ): List<ShoppingItemResDto>

    fun listOwnedItems(memberId: Long): List<OwnedItemResDto>

    /** 같은 이름이 있으면 새로 만들지 않고 보낸 값만 바꾼다. */
    fun addOwnedItem(
        memberId: Long,
        reqDto: CreateOwnedItemReqDto,
    ): OwnedItemResDto

    fun updateOwnedItemExpiry(
        memberId: Long,
        ownedItemId: Long,
        expiresOn: LocalDate?,
    ): OwnedItemResDto

    /** 유통기한이 두 날짜 사이(양 끝 포함)인 보유 물품을 가까운 순서로 찾는다. */
    fun findExpiring(
        memberId: Long,
        from: LocalDate,
        to: LocalDate,
    ): List<OwnedItemResDto>

    fun deleteOwnedItem(
        memberId: Long,
        ownedItemId: Long,
    )

    /** 샀다고 표시한 기록을 최근 것부터 최대 500개 돌려준다. */
    fun findPurchases(memberId: Long): List<PurchaseResDto>

    fun listPantrySuggestions(memberId: Long): List<PantrySuggestionResDto>
}
