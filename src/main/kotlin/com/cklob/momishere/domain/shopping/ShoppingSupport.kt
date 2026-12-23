package com.cklob.momishere.domain.shopping

import com.cklob.momishere.domain.pattern.calculateRecordedCycle
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

const val PANTRY_REPURCHASE_SUGGESTION_DAYS = 14L
const val MAX_PANTRY_SUGGESTIONS = 10

/** 이 시간 안에 체크를 풀면 잘못 누른 것으로 보고 구매를 되돌린다. 그 뒤에는 다시 사려는 것으로 본다. */
val PURCHASE_UNDO_WINDOW: Duration = Duration.ofDays(1)

/** 다시 살 때를 계산할 때 볼 구매 기록 기간(일). */
const val REPURCHASE_WINDOW_DAYS = 365L

/** 마지막으로 산 지 구매 간격의 이 배수를 넘으면 더는 그 간격으로 사지 않는 물품으로 보고 제안하지 않는다. */
const val MAX_REPURCHASE_CYCLES = 3

/** 답한 뒤 구매 간격만큼 다시 제안하지 않되, 간격이 짧아도 이만큼은 쉰다. */
const val MIN_REPURCHASE_SNOOZE_DAYS = 7

// ponytail: 자주 사는 생활용품 이름만 본다. 틀리면 사용자가 category를 정한다. 띄어쓰기를 뺀 소문자로 비교한다.
private val HOUSEHOLD_KEYWORDS =
    listOf(
        listOf("휴지", "티슈", "키친타월", "키친타올", "생리대", "기저귀", "면봉", "화장솜", "마스크", "건전지"),
        listOf("세제", "유연제", "락스", "비누", "샴푸", "컨디셔너", "트리트먼트", "바디워시", "치약", "칫솔", "면도기"),
        listOf("수세미", "고무장갑", "위생장갑", "행주", "쓰레기봉투", "종량제", "지퍼백", "위생백", "호일", "탈취제", "방향제", "제습제", "살충제"),
        listOf("toiletpaper", "papertowel", "tissue", "detergent", "bleach", "soap", "shampoo", "toothpaste", "toothbrush"),
        listOf("trashbag", "garbagebag", "diaper", "battery", "batteries"),
        listOf("トイレットペーパー", "ティッシュ", "キッチンペーパー", "洗剤", "柔軟剤", "漂白剤", "石鹸", "石けん", "シャンプー"),
        listOf("歯磨き粉", "歯ブラシ", "ゴミ袋", "ごみ袋", "おむつ", "電池"),
    ).flatten()

fun normalizeItemName(name: String): String = name.trim().lowercase()

fun guessItemCategory(name: String): ItemCategory {
    val compact = name.lowercase().filterNot { it.isWhitespace() }
    return if (HOUSEHOLD_KEYWORDS.any { it in compact }) ItemCategory.HOUSEHOLD else ItemCategory.FOOD
}

/** 사용자가 정한 분류가 먼저다. 레시피에서 담은 항목은 식재료고, 나머지는 이름으로 짐작한다. */
fun ShoppingItem.resolvedCategory(): ItemCategory =
    category ?: if (source == ItemSource.RECIPE) ItemCategory.FOOD else guessItemCategory(name)

/**
 * 레시피 재료 중 보유하지 않은 것만 남긴다. 재료 목록 자체의 중복도 제거하고, 원래 표기(대소문자 등)는 처음 나온 것을 쓴다.
 */
fun missingIngredients(
    ingredients: List<String>,
    ownedNames: Collection<String>,
): List<String> {
    val owned = ownedNames.map { normalizeItemName(it) }.toSet()
    val seen = mutableSetOf<String>()
    return ingredients.filter { ingredient ->
        val normalized = normalizeItemName(ingredient)
        normalized.isNotEmpty() && normalized !in owned && seen.add(normalized)
    }
}

fun productSearchUrl(itemName: String): String {
    val encoded = URLEncoder.encode(itemName, StandardCharsets.UTF_8)
    return "https://search.shopping.naver.com/search/all?query=$encoded"
}

/**
 * 보유 여부를 물어볼 재료 후보 목록을 만든다.
 * 1순위: 레시피에서 담은 미구매 항목 (최신순)
 * 2순위: 과거에 구매 체크한 항목 중 [PANTRY_REPURCHASE_SUGGESTION_DAYS]일 이상 지난 항목 (최신 구매순)
 * 이미 보유 확인(owned_item)된 재료는 제외한다.
 */
fun buildPantrySuggestions(
    shoppingItems: List<ShoppingItem>,
    ownedItems: List<OwnedItem>,
    now: Instant,
    limit: Int = MAX_PANTRY_SUGGESTIONS,
): List<PantrySuggestionResDto> {
    val ownedNormalized = ownedItems.map { normalizeItemName(it.name) }.toSet()
    val uncheckedNormalized = shoppingItems.filter { !it.checked }.map { normalizeItemName(it.name) }.toSet()
    val seen = mutableSetOf<String>()
    val suggestions = mutableListOf<PantrySuggestionResDto>()

    shoppingItems
        .asSequence()
        .filter { !it.checked && it.source == ItemSource.RECIPE }
        .sortedByDescending { it.createdAt }
        .forEach { item ->
            val normalized = normalizeItemName(item.name)
            if (normalized.isNotEmpty() && normalized !in ownedNormalized && seen.add(normalized)) {
                suggestions.add(
                    PantrySuggestionResDto(
                        name = item.name.trim(),
                        reason = recipeSuggestionReason(item.sourceName),
                        relatedRecipeId = null,
                    ),
                )
            }
        }

    shoppingItems
        .asSequence()
        .filter { it.checked && normalizeItemName(it.name).isNotEmpty() }
        .groupBy { normalizeItemName(it.name) }
        .values
        .map { group -> group.maxBy { it.createdAt } }
        .sortedByDescending { it.createdAt }
        .forEach { item ->
            val normalized = normalizeItemName(item.name)
            if (normalized !in ownedNormalized && normalized !in uncheckedNormalized && seen.add(normalized)) {
                val daysSince = ChronoUnit.DAYS.between(item.createdAt, now)
                if (daysSince >= PANTRY_REPURCHASE_SUGGESTION_DAYS) {
                    suggestions.add(
                        PantrySuggestionResDto(
                            name = item.name.trim(),
                            reason = repurchaseSuggestionReason(daysSince),
                            relatedRecipeId = null,
                        ),
                    )
                }
            }
        }

    return suggestions.take(limit)
}

data class RepurchaseCandidate(
    /** 이 물품을 마지막으로 산 기록 */
    val purchaseId: Long,
    val name: String,
    /** 근거로 쓴 구매 수. 같은 날 산 것은 한 번이다. */
    val purchaseCount: Int,
    val cycleDays: Int,
    val daysSincePurchase: Int,
)

/**
 * 이름이 같은 구매의 간격으로 다시 살 때가 된 물품을 찾는다. 간격은 루틴의 실제 주기와 같은 규칙으로 계산해,
 * 기록이 모자라거나 간격이 고르지 않으면 추측하지 않는다. [excludedNames]는 이미 집에 있거나 장보기 목록에 있는 물품이다.
 */
fun findRepurchaseCandidates(
    purchases: List<Purchase>,
    excludedNames: Collection<String>,
    today: LocalDate,
    zone: ZoneId,
): List<RepurchaseCandidate> {
    val excluded = excludedNames.map { normalizeItemName(it) }.toSet()
    return purchases
        .groupBy { normalizeItemName(it.name) }
        .filterKeys { it !in excluded }
        .values
        .mapNotNull { history ->
            val cycle = calculateRecordedCycle(history.map { it.purchasedAt }, zone) ?: return@mapNotNull null
            val latest = history.maxWith(compareBy({ it.purchasedAt }, { it.id }))
            val daysSince = ChronoUnit.DAYS.between(latest.purchasedAt.atZone(zone).toLocalDate(), today).toInt()
            val snoozedUntil = latest.repurchaseAnsweredOn?.plusDays(maxOf(cycle.cycleDays, MIN_REPURCHASE_SNOOZE_DAYS).toLong())
            RepurchaseCandidate(
                purchaseId = requireNotNull(latest.id),
                name = latest.name.trim(),
                purchaseCount = cycle.gapCount + 1,
                cycleDays = cycle.cycleDays,
                daysSincePurchase = daysSince,
            ).takeIf {
                daysSince in cycle.cycleDays..cycle.cycleDays * MAX_REPURCHASE_CYCLES && (snoozedUntil == null || today >= snoozedUntil)
            }
        }.sortedWith(
            compareByDescending<RepurchaseCandidate> { it.purchaseCount }.thenByDescending { it.daysSincePurchase }.thenBy { it.name },
        )
}

private fun recipeSuggestionReason(sourceName: String?): String =
    if (!sourceName.isNullOrBlank()) {
        "${sourceName.trim()}에 필요해요"
    } else {
        "레시피에 필요해요"
    }

private fun repurchaseSuggestionReason(daysSince: Long): String =
    when {
        daysSince >= 60 -> "${daysSince / 30}달 전 구매 · 남았을까요?"
        daysSince >= 30 -> "지난달 구매 · 남았을까요?"
        else -> "${daysSince / 7}주 전 구매 · 남았을까요?"
    }
