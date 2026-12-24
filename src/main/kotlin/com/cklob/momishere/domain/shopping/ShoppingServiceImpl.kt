package com.cklob.momishere.domain.shopping

import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.exception.requireTexts
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

@Service
@Transactional(readOnly = true)
class ShoppingServiceImpl(
    private val shoppingItemRepository: ShoppingItemRepository,
    private val ownedItemRepository: OwnedItemRepository,
    private val purchaseRepository: PurchaseRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ShoppingService {
    override fun listItems(memberId: Long): List<ShoppingItemResDto> =
        shoppingItemRepository.findAllByMemberId(memberId).map { it.toResDto() }

    @Transactional
    override fun addItem(
        memberId: Long,
        reqDto: CreateShoppingItemReqDto,
    ): ShoppingItemResDto =
        shoppingItemRepository
            .save(ShoppingItem(memberId = memberId, name = reqDto.name, quantity = reqDto.quantity, category = reqDto.category))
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
        reqDto.category?.let { item.category = it }
        return shoppingItemRepository.save(item).toResDto()
    }

    @Transactional
    override fun setChecked(
        memberId: Long,
        itemId: Long,
        checked: Boolean,
    ): ShoppingItemResDto {
        ownedItemRepository.lockByMemberId(memberId)
        val item = findOwnedItem(memberId, itemId)
        // 같은 값을 다시 보내면 구매를 두 번 기록하지 않는다.
        if (item.checked != checked) {
            item.checked = checked
            if (checked) recordPurchase(item) else undoPurchase(itemId)
        }
        return shoppingItemRepository.save(item).toResDto()
    }

    private fun recordPurchase(item: ShoppingItem) {
        val now = clock.instant()
        val category = item.resolvedCategory()
        purchaseRepository.save(
            Purchase(
                memberId = item.memberId,
                shoppingItemId = item.id,
                ownedItemId = if (category == ItemCategory.FOOD) moveToPantry(item, now) else null,
                name = item.name,
                quantity = item.quantity,
                category = category,
                purchasedAt = now,
            ),
        )
    }

    /** 새로 만든 보유 물품의 ID를 돌려준다. 이미 있던 물품이면 사용자가 적은 분량과 유통기한을 그대로 두고 null을 돌려준다. */
    private fun moveToPantry(
        item: ShoppingItem,
        now: Instant,
    ): Long? {
        val existing = findSameOwnedItem(item.memberId, item.name)
        if (existing != null) {
            existing.confirmedAt = now
            ownedItemRepository.save(existing)
            return null
        }
        return ownedItemRepository
            .save(
                OwnedItem(
                    memberId = item.memberId,
                    name = item.name,
                    confirmedAt = now,
                    quantity = item.quantity,
                    category = ItemCategory.FOOD,
                ),
            ).id
    }

    private fun undoPurchase(itemId: Long) {
        val purchase = purchaseRepository.findFirstByShoppingItemIdOrderByIdDesc(itemId) ?: return
        if (Duration.between(purchase.purchasedAt, clock.instant()) > PURCHASE_UNDO_WINDOW) return
        purchaseRepository.delete(purchase)
        // 그 뒤에 다시 확인했거나 유통기한을 적은 물품은 정말 집에 있는 것이라 남긴다.
        purchase.ownedItemId
            ?.let { ownedItemRepository.findById(it).orElse(null) }
            ?.takeIf { it.confirmedAt == purchase.purchasedAt && it.expiresOn == null }
            ?.let { ownedItemRepository.delete(it) }
    }

    private fun findSameOwnedItem(
        memberId: Long,
        name: String,
    ): OwnedItem? = ownedItemRepository.findAllByMemberId(memberId).firstOrNull { normalizeItemName(it.name) == normalizeItemName(name) }

    @Transactional
    override fun deleteItem(
        memberId: Long,
        itemId: Long,
    ) {
        shoppingItemRepository.delete(findOwnedItem(memberId, itemId))
    }

    @Transactional
    override fun restoreItem(
        memberId: Long,
        deleted: ShoppingItemResDto,
    ): ShoppingItemResDto =
        shoppingItemRepository
            .save(
                ShoppingItem(
                    memberId = memberId,
                    name = deleted.name,
                    quantity = deleted.quantity,
                    checked = deleted.checked,
                    source = deleted.source,
                    sourceName = deleted.sourceName,
                    createdAt = deleted.createdAt,
                    category = deleted.category,
                ),
            ).toResDto()

    @Transactional
    override fun addFromRecipe(
        memberId: Long,
        reqDto: AddFromRecipeReqDto,
    ): List<ShoppingItemResDto> {
        // 빈 이름은 전부터 무시했다. 이미 나간 앱을 위해 그대로 둔다.
        requireTexts("ingredients", reqDto.ingredients, maxLength = 100, allowBlank = true)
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
        ownedItemRepository.findAllByMemberId(memberId).sortedBy { it.id }.map { it.toResDto() }

    @Transactional
    override fun addOwnedItem(
        memberId: Long,
        reqDto: CreateOwnedItemReqDto,
    ): OwnedItemResDto {
        ownedItemRepository.lockByMemberId(memberId)
        val ownedItem = findSameOwnedItem(memberId, reqDto.name) ?: OwnedItem(memberId = memberId, name = reqDto.name)
        ownedItem.confirmedAt = clock.instant()
        reqDto.expiresOn?.let { ownedItem.expiresOn = it }
        reqDto.quantity?.let { ownedItem.quantity = it }
        reqDto.category?.let { ownedItem.category = it }
        return ownedItemRepository.save(ownedItem).toResDto()
    }

    @Transactional
    override fun updateOwnedItem(
        memberId: Long,
        ownedItemId: Long,
        reqDto: CreateOwnedItemReqDto,
    ): OwnedItemResDto {
        ownedItemRepository.lockByMemberId(memberId)
        val ownedItem = findPantryItem(memberId, ownedItemId)
        rename(ownedItem, reqDto.name)
        ownedItem.confirmedAt = clock.instant()
        reqDto.quantity?.let { ownedItem.quantity = it }
        return ownedItemRepository.save(ownedItem).toResDto()
    }

    private fun rename(
        ownedItem: OwnedItem,
        name: String,
    ) {
        if (name == ownedItem.name) return
        if (findSameOwnedItem(ownedItem.memberId, name)?.let { it.id != ownedItem.id } == true) {
            throw ExpectedException("같은 이름의 물품이 이미 있습니다.", HttpStatus.CONFLICT)
        }
        ownedItem.name = name
    }

    @Transactional
    override fun deleteOwnedItem(
        memberId: Long,
        ownedItemId: Long,
    ) {
        ownedItemRepository.delete(findPantryItem(memberId, ownedItemId))
    }

    @Transactional
    override fun restoreOwnedItem(
        memberId: Long,
        before: OwnedItemResDto,
    ): OwnedItemResDto {
        ownedItemRepository.lockByMemberId(memberId)
        val ownedItem =
            ownedItemRepository.findById(before.id).orElse(null)?.takeIf { it.memberId == memberId }
                ?: OwnedItem(memberId = memberId, name = before.name)
        rename(ownedItem, before.name)
        ownedItem.confirmedAt = before.confirmedAt
        ownedItem.expiresOn = before.expiresOn
        ownedItem.quantity = before.quantity
        ownedItem.category = before.category
        return ownedItemRepository.save(ownedItem).toResDto()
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

    override fun findPurchases(memberId: Long): List<PurchaseResDto> =
        purchaseRepository.findTop500ByMemberIdOrderByPurchasedAtDescIdDesc(memberId).map { PurchaseResDto(it.name, it.purchasedAt) }

    override fun listPantrySuggestions(memberId: Long): List<PantrySuggestionResDto> {
        // 샀을 때 보유 물품으로 옮긴 식재료가 지금 없으면 사용자가 다 썼다고 지운 것이다. 남았는지 다시 묻지 않는다.
        val movedItemIds =
            purchaseRepository.findAllByMemberIdAndCategory(memberId, ItemCategory.FOOD).mapNotNull { it.shoppingItemId }.toSet()
        val shoppingItems =
            shoppingItemRepository.findAllByMemberId(memberId).filterNot { it.checked && it.id in movedItemIds }
        val ownedItems = ownedItemRepository.findAllByMemberId(memberId)
        return buildPantrySuggestions(shoppingItems, ownedItems, clock.instant())
    }

    override fun listRepurchaseCandidates(memberId: Long): List<RepurchaseCandidate> {
        val today = LocalDate.now(clock)
        val from = today.minusDays(REPURCHASE_WINDOW_DAYS).atStartOfDay(clock.zone).toInstant()
        val purchases = purchaseRepository.findAllByMemberIdAndPurchasedAtGreaterThanEqual(memberId, from)
        val ownedNames = ownedItemRepository.findAllByMemberId(memberId).map { it.name }
        val listedNames = shoppingItemRepository.findAllByMemberIdAndCheckedFalse(memberId).map { it.name }
        return findRepurchaseCandidates(purchases, ownedNames + listedNames, today, clock.zone)
    }

    @Transactional
    override fun acceptRepurchase(
        memberId: Long,
        purchaseId: Long,
    ) {
        ownedItemRepository.lockByMemberId(memberId)
        val purchase = purchaseRepository.findById(purchaseId).orElse(null)?.takeIf { it.memberId == memberId }
        val today = LocalDate.now(clock)
        // 두 번 눌러도 한 번만 담는다.
        if (purchase?.repurchaseAnsweredOn == today) return
        if (purchase == null || listRepurchaseCandidates(memberId).none { it.purchaseId == purchaseId }) {
            throw ExpectedException("지금은 없는 제안입니다. 다시 불러와 주세요.", HttpStatus.CONFLICT)
        }
        purchase.repurchaseAnsweredOn = today
        purchaseRepository.save(purchase)
        shoppingItemRepository.save(ShoppingItem(memberId = memberId, name = purchase.name.trim(), category = purchase.category))
    }

    @Transactional
    override fun rejectRepurchase(
        memberId: Long,
        purchaseId: Long,
    ) {
        ownedItemRepository.lockByMemberId(memberId)
        if (listRepurchaseCandidates(memberId).none { it.purchaseId == purchaseId }) return
        purchaseRepository.findById(purchaseId).ifPresent {
            it.repurchaseAnsweredOn = LocalDate.now(clock)
            purchaseRepository.save(it)
        }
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
