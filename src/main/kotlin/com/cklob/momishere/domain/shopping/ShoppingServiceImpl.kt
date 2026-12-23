package com.cklob.momishere.domain.shopping

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate

@Service
@Transactional(readOnly = true)
class ShoppingServiceImpl(
    private val shoppingItemRepository: ShoppingItemRepository,
    private val ownedItemRepository: OwnedItemRepository,
    private val clock: Clock = Clock.systemUTC(),
) : ShoppingService {
    override fun listItems(memberId: Long): List<ShoppingItemResDto> =
        shoppingItemRepository.findAllByMemberId(memberId).map { it.toResDto() }

    @Transactional
    override fun addItem(
        memberId: Long,
        reqDto: CreateShoppingItemReqDto,
    ): ShoppingItemResDto =
        shoppingItemRepository
            .save(ShoppingItem(memberId = memberId, name = reqDto.name, quantity = reqDto.quantity))
            .toResDto()

    @Transactional
    override fun updateItem(
        memberId: Long,
        itemId: Long,
        reqDto: UpdateShoppingItemReqDto,
    ): ShoppingItemResDto {
        val item = findOwnedItem(memberId, itemId)
        item.name = reqDto.name
        item.quantity = reqDto.quantity
        return shoppingItemRepository.save(item).toResDto()
    }

    @Transactional
    override fun setChecked(
        memberId: Long,
        itemId: Long,
        checked: Boolean,
    ): ShoppingItemResDto {
        val item = findOwnedItem(memberId, itemId)
        item.checked = checked
        return shoppingItemRepository.save(item).toResDto()
    }

    @Transactional
    override fun deleteItem(
        memberId: Long,
        itemId: Long,
    ) {
        shoppingItemRepository.delete(findOwnedItem(memberId, itemId))
    }

    @Transactional
    override fun addFromRecipe(
        memberId: Long,
        reqDto: AddFromRecipeReqDto,
    ): List<ShoppingItemResDto> {
        val ownedNames = ownedItemRepository.findAllByMemberId(memberId).map { it.name }
        val alreadyListedNames = shoppingItemRepository.findAllByMemberIdAndCheckedFalse(memberId).map { it.name }
        val missing = missingIngredients(reqDto.ingredients, ownedNames + alreadyListedNames)
        val items =
            missing.map {
                ShoppingItem(memberId = memberId, name = it, source = ItemSource.RECIPE, sourceName = reqDto.recipeName)
            }
        return shoppingItemRepository.saveAll(items).map { it.toResDto() }
    }

    override fun listOwnedItems(memberId: Long): List<OwnedItemResDto> =
        ownedItemRepository.findAllByMemberId(memberId).map { it.toResDto() }

    @Transactional
    override fun addOwnedItem(
        memberId: Long,
        reqDto: CreateOwnedItemReqDto,
    ): OwnedItemResDto =
        ownedItemRepository.save(OwnedItem(memberId = memberId, name = reqDto.name, expiresOn = reqDto.expiresOn)).toResDto()

    @Transactional
    override fun deleteOwnedItem(
        memberId: Long,
        ownedItemId: Long,
    ) {
        ownedItemRepository.delete(findPantryItem(memberId, ownedItemId))
    }

    @Transactional
    override fun updateOwnedItemExpiry(
        memberId: Long,
        ownedItemId: Long,
        expiresOn: LocalDate?,
    ): OwnedItemResDto {
        val ownedItem = findPantryItem(memberId, ownedItemId)
        ownedItem.expiresOn = expiresOn
        return ownedItemRepository.save(ownedItem).toResDto()
    }

    override fun findExpiring(
        memberId: Long,
        from: LocalDate,
        to: LocalDate,
    ): List<OwnedItemResDto> =
        ownedItemRepository.findAllByMemberIdAndExpiresOnBetweenOrderByExpiresOnAscIdAsc(memberId, from, to).map { it.toResDto() }

    private fun findPantryItem(
        memberId: Long,
        ownedItemId: Long,
    ): OwnedItem {
        val ownedItem =
            ownedItemRepository.findById(ownedItemId).orElseThrow {
                ExpectedException("존재하지 않는 보유 물품입니다.", HttpStatus.NOT_FOUND)
            }
        if (ownedItem.memberId != memberId) {
            throw ExpectedException("본인의 보유 물품만 바꿀 수 있습니다.", HttpStatus.FORBIDDEN)
        }
        return ownedItem
    }

    override fun listPantrySuggestions(memberId: Long): List<PantrySuggestionResDto> {
        val shoppingItems = shoppingItemRepository.findAllByMemberId(memberId)
        val ownedItems = ownedItemRepository.findAllByMemberId(memberId)
        return buildPantrySuggestions(shoppingItems, ownedItems, clock.instant())
    }

    private fun findOwnedItem(
        memberId: Long,
        itemId: Long,
    ): ShoppingItem {
        val item =
            shoppingItemRepository.findById(itemId).orElseThrow {
                ExpectedException("존재하지 않는 장보기 항목입니다.", HttpStatus.NOT_FOUND)
            }
        if (item.memberId != memberId) {
            throw ExpectedException("본인의 장보기 목록만 바꿀 수 있습니다.", HttpStatus.FORBIDDEN)
        }
        return item
    }
}
