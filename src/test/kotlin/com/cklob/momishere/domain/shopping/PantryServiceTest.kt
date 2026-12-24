package com.cklob.momishere.domain.shopping

import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PantryServiceTest {
    private val items = mutableMapOf<Long, ShoppingItem>()
    private val owned = mutableMapOf<Long, OwnedItem>()
    private val purchases = mutableMapOf<Long, Purchase>()
    private var now = Instant.parse("2026-12-18T00:00:00Z")

    private val clock =
        object : Clock() {
            override fun instant() = now

            override fun getZone(): ZoneId = ZoneOffset.UTC

            override fun withZone(zone: ZoneId) = this
        }

    private val service =
        ShoppingServiceImpl(
            shoppingItemRepository =
                mock(ShoppingItemRepository::class.java) {
                    when (it.method.name) {
                        "findById" -> Optional.ofNullable(items[it.getArgument<Long>(0)])
                        "findAllByMemberId" -> items.values.filter { item -> item.memberId == it.getArgument<Long>(0) }
                        "findAllByMemberIdAndCheckedFalse" ->
                            items.values.filter { item -> item.memberId == it.getArgument<Long>(0) && !item.checked }
                        "save" -> saveItem(it.getArgument(0))
                        "delete" -> items.remove(it.getArgument<ShoppingItem>(0).id).let { null }
                        else -> null
                    }
                },
            ownedItemRepository =
                mock(OwnedItemRepository::class.java) {
                    when (it.method.name) {
                        "findById" -> Optional.ofNullable(owned[it.getArgument<Long>(0)])
                        "findAllByMemberId" -> owned.values.filter { item -> item.memberId == it.getArgument<Long>(0) }
                        "save" -> saveOwned(it.getArgument(0))
                        "delete" -> owned.remove(it.getArgument<OwnedItem>(0).id).let { null }
                        else -> null
                    }
                },
            purchaseRepository =
                mock(PurchaseRepository::class.java) {
                    when (it.method.name) {
                        "findFirstByShoppingItemIdOrderByIdDesc" ->
                            purchases.values.lastOrNull { purchase -> purchase.shoppingItemId == it.getArgument<Long>(0) }
                        "findTop500ByMemberIdOrderByPurchasedAtDescIdDesc" ->
                            purchases.values
                                .filter { purchase ->
                                    purchase.memberId == it.getArgument<Long>(0)
                                }.sortedByDescending { p -> p.purchasedAt }
                        "findAllByMemberIdAndCategory" ->
                            purchases.values.filter { purchase -> purchase.category == it.getArgument<ItemCategory>(1) }
                        "findAllByMemberIdAndPurchasedAtGreaterThanEqual" ->
                            purchases.values.filter { purchase ->
                                purchase.memberId == it.getArgument<Long>(0) && purchase.purchasedAt >= it.getArgument<Instant>(1)
                            }
                        "findById" -> Optional.ofNullable(purchases[it.getArgument<Long>(0)])
                        "save" -> savePurchase(it.getArgument(0))
                        "delete" -> purchases.remove(it.getArgument<Purchase>(0).id).let { null }
                        else -> null
                    }
                },
            clock = clock,
        )

    private fun saveItem(item: ShoppingItem): ShoppingItem {
        if (item.id != null) return item
        val id = (items.keys.maxOrNull() ?: 0) + 1
        val saved = with(item) { ShoppingItem(memberId, name, quantity, checked, source, sourceName, createdAt, category, id) }
        items[id] = saved
        return saved
    }

    private fun saveOwned(item: OwnedItem): OwnedItem {
        val id = item.id ?: ((owned.keys.maxOrNull() ?: 0) + 1)
        val saved = OwnedItem(item.memberId, item.name, item.confirmedAt, item.expiresOn, item.quantity, item.category, id)
        owned[id] = saved
        return saved
    }

    private fun savePurchase(purchase: Purchase): Purchase {
        val id = purchase.id ?: ((purchases.keys.maxOrNull() ?: 0) + 1)
        val saved =
            with(
                purchase,
            ) { Purchase(memberId, shoppingItemId, ownedItemId, name, quantity, category, purchasedAt, repurchaseAnsweredOn, id) }
        purchases[id] = saved
        return saved
    }

    private fun item(
        id: Long,
        name: String,
        quantity: String? = null,
        memberId: Long = MEMBER_ID,
    ) = ShoppingItem(memberId, name, quantity, id = id, createdAt = now).also { items[id] = it }

    @Test
    fun `식재료를 샀다고 표시하면 구매를 기록하고 보유 물품으로 옮긴다`() {
        item(1, "우유", "2개")

        service.setChecked(MEMBER_ID, 1, true)
        // 같은 요청을 다시 보내도 한 번만 산 것이다.
        service.setChecked(MEMBER_ID, 1, true)

        val milk = owned.values.single()
        assertEquals(listOf("우유", "2개", ItemCategory.FOOD), listOf(milk.name, milk.quantity, milk.category))
        val purchase = purchases.values.single()
        assertEquals(listOf("우유", "2개", now, milk.id), listOf(purchase.name, purchase.quantity, purchase.purchasedAt, purchase.ownedItemId))
    }

    @Test
    fun `생활용품은 구매만 기록하고 보유 물품으로 옮기지 않는다`() {
        item(1, "휴지 30롤")

        val result = service.setChecked(MEMBER_ID, 1, true)

        assertEquals(ItemCategory.HOUSEHOLD, result.category)
        assertEquals(emptyList(), owned.values.toList())
        assertEquals(ItemCategory.HOUSEHOLD, purchases.values.single().category)
    }

    @Test
    fun `구매 기록은 본인 것만 최근 것부터 돌려준다`() {
        item(1, "휴지")
        item(2, "우유")
        item(3, "세제", memberId = 2L)
        service.setChecked(MEMBER_ID, 1, true)
        service.setChecked(2L, 3, true)
        now += Duration.ofDays(1)
        service.setChecked(MEMBER_ID, 2, true)

        assertEquals(listOf("우유", "휴지"), service.findPurchases(MEMBER_ID).map { it.name })
        assertEquals(now, service.findPurchases(MEMBER_ID).first().purchasedAt)
        assertEquals(listOf("세제"), service.findPurchases(2L).map { it.name })
    }

    @Test
    fun `이미 있는 재료를 사면 새로 만들지 않고 적어 둔 값을 남긴다`() {
        saveOwned(OwnedItem(MEMBER_ID, "Milk", now.minusSeconds(100), LocalDate.of(2026, 12, 20), "반 통"))
        item(1, " milk ", "2개")

        service.setChecked(MEMBER_ID, 1, true)
        val milk = owned.values.single()
        assertEquals(listOf(now, LocalDate.of(2026, 12, 20), "반 통"), listOf(milk.confirmedAt, milk.expiresOn, milk.quantity))

        // 원래 있던 재료라 체크를 풀어도 지우지 않는다.
        service.setChecked(MEMBER_ID, 1, false)
        assertEquals(1, owned.size)
        assertEquals(0, purchases.size)
    }

    @Test
    fun `지운 장보기 항목은 모든 값이 같게 다시 만든다`() {
        val recipe = ShoppingItem(MEMBER_ID, "두부", "한 모", true, ItemSource.RECIPE, "김치찌개", now.minusSeconds(100), id = 1L)

        val restored = service.restoreItem(MEMBER_ID, recipe.toResDto())

        assertEquals(recipe.toResDto().copy(id = restored.id), restored)
    }

    @Test
    fun `보유 물품은 남아 있으면 값만 되돌리고 지웠거나 다른 회원의 것이면 새로 만든다`() {
        val before = saveOwned(OwnedItem(MEMBER_ID, "두부", now.minusSeconds(100), LocalDate.of(2026, 12, 20), "반 모")).toResDto()
        service.addOwnedItem(MEMBER_ID, CreateOwnedItemReqDto(name = "두부", expiresOn = LocalDate.of(2026, 12, 30), quantity = "한 모"))

        assertEquals(before, service.restoreOwnedItem(MEMBER_ID, before))
        assertEquals(1, owned.size)

        assertEquals(before.copy(id = 2), service.restoreOwnedItem(2L, before))
        assertEquals(listOf(MEMBER_ID, 2L), owned.values.map { it.memberId })

        service.deleteOwnedItem(MEMBER_ID, before.id)
        assertEquals("반 모", service.restoreOwnedItem(MEMBER_ID, before).quantity)
    }

    @Test
    fun `하루 안에 체크를 풀면 구매 기록과 그때 생긴 재료를 되돌린다`() {
        item(1, "우유")
        service.setChecked(MEMBER_ID, 1, true)
        now += Duration.ofDays(1)

        service.setChecked(MEMBER_ID, 1, false)

        assertEquals(0, purchases.size)
        assertEquals(0, owned.size)
    }

    @Test
    fun `하루가 지나 체크를 풀면 다시 사려는 것으로 보고 기록과 재료를 남긴다`() {
        item(1, "우유")
        service.setChecked(MEMBER_ID, 1, true)
        now += Duration.ofDays(1).plusSeconds(1)

        service.setChecked(MEMBER_ID, 1, false)
        service.setChecked(MEMBER_ID, 1, true)

        assertEquals(2, purchases.size)
        assertEquals(1, owned.size)
    }

    @Test
    fun `산 뒤에 유통기한을 적었거나 다시 확인한 재료는 체크를 풀어도 남긴다`() {
        item(1, "우유")
        item(2, "두부")
        service.setChecked(MEMBER_ID, 1, true)
        service.setChecked(MEMBER_ID, 2, true)
        service.updateOwnedItemExpiry(MEMBER_ID, purchases.getValue(1).ownedItemId!!, LocalDate.of(2026, 12, 25))
        now += Duration.ofMinutes(1)
        service.addOwnedItem(MEMBER_ID, CreateOwnedItemReqDto("두부"))

        service.setChecked(MEMBER_ID, 1, false)
        service.setChecked(MEMBER_ID, 2, false)

        assertEquals(listOf("우유", "두부"), owned.values.map { it.name })
        assertEquals(0, purchases.size)
    }

    @Test
    fun `같은 이름의 보유 물품을 다시 추가하면 보낸 값만 바꾼다`() {
        val first = service.addOwnedItem(MEMBER_ID, CreateOwnedItemReqDto("두부", LocalDate.of(2026, 12, 20), "반 모"))
        val second = service.addOwnedItem(MEMBER_ID, CreateOwnedItemReqDto(" 두부", quantity = "한 모"))

        assertEquals(first.id, second.id)
        assertEquals(listOf(LocalDate.of(2026, 12, 20), "한 모"), listOf(second.expiresOn, second.quantity))
        assertEquals(1, owned.size)
    }

    @Test
    fun `샀다가 다 써서 지운 재료는 남았는지 다시 묻지 않는다`() {
        item(1, "우유")
        item(2, "휴지")
        service.setChecked(MEMBER_ID, 1, true)
        service.setChecked(MEMBER_ID, 2, true)
        service.deleteOwnedItem(MEMBER_ID, owned.keys.single())
        now += Duration.ofDays(20)

        assertEquals(listOf("휴지"), service.listPantrySuggestions(MEMBER_ID).map { it.name })
    }

    @Test
    fun `레시피 재료에 null이나 너무 긴 이름이 있으면 400이다`() {
        listOf("null", "\"${"가".repeat(101)}\"").forEach {
            val reqDto = jacksonObjectMapper().readValue<AddFromRecipeReqDto>("""{"recipeName":"찌개","ingredients":["두부",$it]}""")

            val e = assertFailsWith<ExpectedException> { service.addFromRecipe(MEMBER_ID, reqDto) }

            assertEquals(HttpStatus.BAD_REQUEST, e.status)
        }
    }

    @Test
    fun `남의 장보기 항목은 체크할 수 없고 아무것도 남기지 않는다`() {
        item(1, "우유", memberId = 2L)

        val e = assertFailsWith<ExpectedException> { service.setChecked(MEMBER_ID, 1, true) }

        assertEquals(HttpStatus.FORBIDDEN, e.status)
        assertEquals(0, purchases.size)
        assertEquals(0, owned.size)
        assertNull(items.getValue(1).category)
    }

    @Test
    fun `다시 살 때가 된 물품을 두 번 수락해도 장보기에 한 번만 담는다`() {
        val purchaseId = buyEveryTenDays("우리집 휴지", category = ItemCategory.HOUSEHOLD)
        assertEquals(
            listOf(RepurchaseCandidate(purchaseId, "우리집 휴지", purchaseCount = 4, cycleDays = 10, daysSincePurchase = 12)),
            service.listRepurchaseCandidates(MEMBER_ID),
        )

        repeat(2) { service.acceptRepurchase(MEMBER_ID, purchaseId) }

        val added = items.values.single()
        assertEquals(
            listOf("우리집 휴지", null, false, ItemCategory.HOUSEHOLD),
            listOf(added.name, added.quantity, added.checked, added.category),
        )
        assertEquals(emptyList(), service.listRepurchaseCandidates(MEMBER_ID))

        // 담은 항목을 지워도 답한 제안이라 바로 다시 묻지 않는다.
        service.deleteItem(MEMBER_ID, requireNotNull(added.id))
        assertEquals(emptyList(), service.listRepurchaseCandidates(MEMBER_ID))
    }

    @Test
    fun `거절하면 담지 않고 구매 간격만큼 지난 뒤에 다시 제안한다`() {
        val purchaseId = buyEveryTenDays("휴지")

        service.rejectRepurchase(MEMBER_ID, purchaseId)

        assertEquals(0, items.size)
        now += Duration.ofDays(9)
        assertEquals(emptyList(), service.listRepurchaseCandidates(MEMBER_ID))
        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.acceptRepurchase(MEMBER_ID, purchaseId) }.status)
        now += Duration.ofDays(1)
        assertEquals(listOf("휴지"), service.listRepurchaseCandidates(MEMBER_ID).map { it.name })
    }

    @Test
    fun `이미 장보기 목록이나 보유 물품에 있으면 다시 사자고 하지 않는다`() {
        val milk = buyEveryTenDays("Milk")
        buyEveryTenDays("휴지")
        saveOwned(OwnedItem(MEMBER_ID, " milk "))
        item(1, "휴지 ")

        assertEquals(emptyList(), service.listRepurchaseCandidates(MEMBER_ID))
        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.acceptRepurchase(MEMBER_ID, milk) }.status)

        // 산 항목은 목록에 남아 있어도 살 것이 아니다.
        items.getValue(1).checked = true
        assertEquals(listOf("휴지"), service.listRepurchaseCandidates(MEMBER_ID).map { it.name })
    }

    @Test
    fun `다른 회원의 구매 기록은 쓰지 않고 답할 수도 없다`() {
        val purchaseId = buyEveryTenDays("휴지", memberId = 2L)

        assertEquals(emptyList(), service.listRepurchaseCandidates(MEMBER_ID))
        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.acceptRepurchase(MEMBER_ID, purchaseId) }.status)
        service.rejectRepurchase(MEMBER_ID, purchaseId)

        assertEquals(0, items.size)
        assertNull(purchases.getValue(purchaseId).repurchaseAnsweredOn)
    }

    @Test
    fun `보유 물품은 보낸 값만 바꾸고 되돌리면 이름까지 돌아온다`() {
        val tofu = requireNotNull(saveOwned(OwnedItem(MEMBER_ID, "두부", now, LocalDate.parse("2026-12-20"), "반 모")).id)
        val before = service.listOwnedItems(MEMBER_ID).single()
        now = now.plusSeconds(60)

        val renamed = service.updateOwnedItem(MEMBER_ID, tofu, CreateOwnedItemReqDto("순두부"))

        assertEquals(before.copy(name = "순두부", confirmedAt = now), renamed)
        assertEquals("한 모", service.updateOwnedItem(MEMBER_ID, tofu, CreateOwnedItemReqDto("순두부", quantity = "한 모")).quantity)
        assertEquals(before, service.restoreOwnedItem(MEMBER_ID, before))
    }

    @Test
    fun `이미 있는 이름으로는 바꾸지 못하고 다른 회원의 보유 물품은 바꾸지 못한다`() {
        val tofu = requireNotNull(saveOwned(OwnedItem(MEMBER_ID, "두부")).id)
        saveOwned(OwnedItem(MEMBER_ID, "순두부"))

        fun status(
            memberId: Long,
            name: String,
        ) = assertFailsWith<ExpectedException> { service.updateOwnedItem(memberId, tofu, CreateOwnedItemReqDto(name)) }.status

        assertEquals(HttpStatus.CONFLICT, status(MEMBER_ID, "순두부"))
        assertEquals(HttpStatus.FORBIDDEN, status(2L, "연두부"))
        assertEquals("두부", owned.getValue(tofu).name)
    }

    /** 10일마다 네 번 샀고 마지막으로 산 지 12일 됐다. 마지막 구매의 ID를 돌려준다. */
    private fun buyEveryTenDays(
        name: String,
        memberId: Long = MEMBER_ID,
        category: ItemCategory = guessItemCategory(name),
    ): Long =
        listOf(42L, 32L, 22L, 12L)
            .map { savePurchase(Purchase(memberId, null, null, name, "1개", category, now.minus(Duration.ofDays(it)))) }
            .last()
            .let { requireNotNull(it.id) }

    private companion object {
        const val MEMBER_ID = 1L
    }
}
