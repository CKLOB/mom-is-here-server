package com.cklob.momishere.domain.shopping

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

    fun addOwnedItem(
        memberId: Long,
        reqDto: CreateOwnedItemReqDto,
    ): OwnedItemResDto

    fun deleteOwnedItem(
        memberId: Long,
        ownedItemId: Long,
    )

    fun listPantrySuggestions(memberId: Long): List<PantrySuggestionResDto>
}
