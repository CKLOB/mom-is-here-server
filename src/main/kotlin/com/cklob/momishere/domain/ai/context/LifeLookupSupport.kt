package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeResDto
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.shopping.PurchaseResDto
import com.cklob.momishere.global.ai.client.models.LifeCompletion
import com.cklob.momishere.global.ai.client.models.LifeLookup
import com.cklob.momishere.global.ai.client.models.LifePurchase
import com.cklob.momishere.global.ai.client.models.LifeRecipe
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

// 질문 하나에 더 넣는 상한이다. AI 서비스 LifeLookup의 상한보다 작아야 한다.
private const val MAX_FOUND_EVENTS = 20
private const val MAX_NAMED_EVENTS = 10
private const val MAX_NEXT_EVENTS = 5
private const val MAX_FOUND_PURCHASES = 10
private const val MAX_FOUND_COMPLETIONS = 5
const val MAX_FOUND_RECIPES = 2
private const val MAX_RECIPE_CONTENT = 300
private const val MAX_RECIPE_INGREDIENTS = 30
private const val MAX_RECIPE_INGREDIENT = 100
private const val MAX_RECIPE_STEPS = 15
private const val MAX_RECIPE_STEP = 200

/** 쓸 수 있는지 다시 확인할 수 없는 다른 사람의 글을 근거로 남기는 값. 없는 글의 ID라 그 답변과 통화 요약은 AI에 다시 보내지 않는다. */
const val UNTRACKED_FAMILY_ITEM_ID = 0L

// 레시피 이름은 이만큼 겹치거나 통째로 겹쳐야 한다. "김치 국물"이 "김치찌개"를 부르지 않게 한다.
private const val MIN_RECIPE_MATCH = 3

private val SCHEDULE = Regex("일정|약속|예약|스케줄|schedule|appointment|予定|約束|予約", RegexOption.IGNORE_CASE)
private val PURCHASE = Regex("샀|구매|구입|산 (적|게|거|날|지)|장 ?(봤|본)|\\b(bought|buy|purchased?)\\b|買っ|購入", RegexOption.IGNORE_CASE)
private val RECORD =
    Regex(
        "언제|며칠|몇 ?월|몇 ?시|날짜|마지막|얼마나 (됐|되|지났)|얼마 ?만에|\\b(when|last time|how long ago)\\b|いつ|何日|最後",
        RegexOption.IGNORE_CASE,
    )
private val COOKING =
    Regex(
        "어떻게|레시피|끓|만드|만들|재료|요리|조리|볶|굽|구워|무치|무쳐|알려|\\b(how|recipe|cook|make|ingredients?)\\b|作り方|作る|レシピ|材料",
        RegexOption.IGNORE_CASE,
    )
private val FOLLOW_UP = Regex("그거|그건|그게|그걸|그것|\\b(it|that|those)\\b|それ", RegexOption.IGNORE_CASE)

// 이름을 맞출 때 빼는 말. 질문에 늘 나와 아무 제목하고나 맞는다.
private val COMMON =
    Regex(
        "언제|며칠|일정|스케줄|다음|이번|지난|마지막|최근|오늘|내일|우리|予定|最後|最近|" +
            "\\b(the|an?|my|to|of|for|in|on|at|is|and|with|next|last|when|schedule)\\b",
        RegexOption.IGNORE_CASE,
    )
private val RECIPE_COMMON =
    Regex("엄마|아빠|어머니|아버지|할머니|할아버지|레시피|요리|만드는|만들기|끓이기|방법|\\b(mom|dad|recipe)\\b|レシピ|作り方", RegexOption.IGNORE_CASE)

/**
 * 이번 질문이 회원의 어떤 기록을 묻는지. AI를 더 부르지 않고 낱말과 날짜 표현만 본다.
 *
 * ponytail: 낱말 규칙이라 "그날 뭐 했더라"처럼 돌려 물으면 놓친다. 그러면 AI가 모르겠다고 답한다. 자주 놓치면 낱말을 더한다.
 */
data class LifeQuestion(
    private val question: String,
    private val previousQuestion: String?,
    private val today: LocalDate,
) {
    /** 이름을 맞출 글. "그거 언제 샀지?"처럼 가리키는 말이 있을 때만 앞 질문을 붙인다. */
    val text: String = if (previousQuestion != null && question.contains(FOLLOW_UP)) "$previousQuestion $question" else question
    val period: LifePeriod? = findPeriod(question, today)
    val asksSchedule: Boolean = question.contains(SCHEDULE)
    val asksEvents: Boolean = period != null || asksSchedule
    val asksPurchase: Boolean = question.contains(PURCHASE)
    val asksCooking: Boolean = question.contains(COOKING)
    val asksRecord: Boolean = asksEvents || asksPurchase || question.contains(RECORD)
}

/** 한국 날짜 기간. 양 끝을 포함한다. */
data class LifePeriod(
    val from: LocalDate,
    val to: LocalDate,
) {
    fun overlaps(
        start: LocalDate,
        end: LocalDate = start,
    ): Boolean = start <= to && end >= from
}

private val OFFSETS =
    mapOf(
        "다다음" to 2L,
        "다음" to 1L,
        "이번" to 0L,
        "지난" to -1L,
        "저번" to -1L,
        "지지난" to -2L,
        "저저번" to -2L,
        "再来" to 2L,
        "来" to 1L,
        "今" to 0L,
        "先" to -1L,
        "next" to 1L,
        "this" to 0L,
        "last" to -1L,
    )
private val YEAR_WORDS = mapOf("재작년" to -2L, "작년" to -1L, "지난해" to -1L, "올해" to 0L, "내년" to 1L, "去年" to -1L, "今年" to 0L, "来年" to 1L)
private val DAY_WORDS = mapOf("그저께" to -2L, "그제" to -2L, "어제" to -1L, "yesterday" to -1L, "昨日" to -1L)

private val YEAR_WORD = Regex(YEAR_WORDS.keys.joinToString("|") + "|\\b(next|this|last) year\\b", RegexOption.IGNORE_CASE)
private val DATE = Regex("(?:(20\\d\\d)\\s*[년年]\\s*)?(?<!\\d)(\\d{1,2})\\s*[월月](?:\\s*(\\d{1,2})\\s*[일日])?")
private val RELATIVE =
    Regex(
        "(다다음|다음|이번|지지난|저저번|지난|저번)\\s*(주(?![문소])|달)|(再来|来|今|先)(週|月)|\\b(next|this|last)\\s+(week|month)\\b",
        RegexOption.IGNORE_CASE,
    )
private val DISTANCE = Regex("(\\d{1,3})\\s*(일|주|달|개월)\\s*(뒤|후|전)")
private val DAY = Regex("(?<!\\d)(\\d{1,2})\\s*[일日](?!\\s*(간|동안|치|째|마다|정도|만))")
private val DAY_WORD = Regex(DAY_WORDS.keys.joinToString("|"), RegexOption.IGNORE_CASE)

/**
 * 질문에 나온 날짜나 기간. 연도 없는 달은 오늘에서 가까운 쪽으로 읽는다.
 *
 * ponytail: "한 달 전", "추석", 영어 달 이름은 읽지 않는다. 이름이 맞는 기록은 기간 없이도 찾는다.
 */
fun findPeriod(
    question: String,
    today: LocalDate,
): LifePeriod? =
    try {
        findDate(question, today) ?: findRelative(question, today) ?: findDay(question, today) ?: findYearOffset(question)?.let {
            wholeUnit(today.plusYears(it), ChronoUnit.YEARS)
        }
    } catch (e: DateTimeException) {
        null // "2월 30일"처럼 없는 날짜
    }

private fun findDate(
    question: String,
    today: LocalDate,
): LifePeriod? {
    val (yearText, monthText, dayText) = DATE.find(question)?.destructured ?: return null
    val month = monthText.toInt()
    val year =
        yearText.toIntOrNull()
            ?: findYearOffset(question)?.let { today.year + it.toInt() }
            ?: (today.year + 1 downTo today.year - 1).minBy { abs((it - today.year) * 12 + month - today.monthValue) }
    val first = LocalDate.of(year, month, 1)
    return dayText.toIntOrNull()?.let { day -> first.withDayOfMonth(day).let { LifePeriod(it, it) } } ?: wholeUnit(first, ChronoUnit.MONTHS)
}

private fun findRelative(
    question: String,
    today: LocalDate,
): LifePeriod? {
    RELATIVE.find(question)?.let { found ->
        val (offset, unit) = found.groupValues.drop(1).filter { it.isNotEmpty() }
        return shift(today, OFFSETS.getValue(offset.lowercase()), unit)
    }
    val (count, unit, direction) = DISTANCE.find(question)?.destructured ?: return null
    return shift(today, if (direction == "전") -count.toLong() else count.toLong(), unit)
}

private fun shift(
    today: LocalDate,
    offset: Long,
    unit: String,
): LifePeriod =
    when (unit.lowercase()) {
        "일" -> today.plusDays(offset).let { LifePeriod(it, it) }
        "주", "週", "week" -> wholeUnit(today.plusWeeks(offset), ChronoUnit.WEEKS)
        else -> wholeUnit(today.plusMonths(offset), ChronoUnit.MONTHS)
    }

private fun findDay(
    question: String,
    today: LocalDate,
): LifePeriod? {
    val day =
        DAY_WORD.find(question)?.let { today.plusDays(DAY_WORDS.getValue(it.value.lowercase())) }
            ?: DAY.find(question)?.let {
                val sameMonth = today.withDayOfMonth(it.groupValues[1].toInt())
                if (sameMonth < today) sameMonth.plusMonths(1) else sameMonth
            }
            ?: return null
    return LifePeriod(day, day)
}

private fun findYearOffset(question: String): Long? =
    YEAR_WORD.find(question)?.let { YEAR_WORDS[it.value] ?: OFFSETS.getValue(it.groupValues[1].lowercase()) }

private fun wholeUnit(
    day: LocalDate,
    unit: ChronoUnit,
): LifePeriod =
    when (unit) {
        ChronoUnit.WEEKS -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { LifePeriod(it, it.plusDays(6)) }
        ChronoUnit.MONTHS -> LifePeriod(day.withDayOfMonth(1), day.with(TemporalAdjusters.lastDayOfMonth()))
        else -> LifePeriod(day.withDayOfYear(1), day.with(TemporalAdjusters.lastDayOfYear()))
    }

private val WORD = Regex("[가-힣]+|\\p{IsHan}+|[\\p{IsKatakana}ー]+|[a-z0-9]+")
private val PARTICLE = Regex("(이랑|하고|까지|부터|은|는|이|가|을|를|도|랑|에|의)$")

private fun words(text: String): List<String> = WORD.findAll(text.lowercase()).map { it.value }.toList()

/**
 * [text]에 이름이 나온 항목 중 가장 많이 겹치는 것만 원래 순서로 남긴다. 조사와 띄어쓰기 차이는 무시한다.
 * [minLength]자 이상 겹치거나 이름이 통째로 겹쳐야 한다.
 *
 * ponytail: 히라가나로만 쓴 이름은 찾지 못한다. 일본어에서 이름과 조사를 가르려면 형태소 분석이 필요하다.
 */
fun <T> matchByName(
    text: String,
    items: List<T>,
    minLength: Int = 1,
    name: (T) -> String,
): List<T> {
    val asked = words(text.replace(COMMON, " "))
    val scored =
        items.map { item ->
            val nameWords = words(name(item))
            item to asked.sumOf { overlap(it, nameWords) }.takeIf { it >= minOf(minLength, nameWords.sumOf(String::length)) }
        }
    val best = scored.maxOfOrNull { it.second ?: 0 } ?: 0
    return if (best == 0) emptyList() else scored.filter { it.second == best }.map { it.first }
}

private fun overlap(
    word: String,
    nameWords: List<String>,
): Int {
    // 영어는 낱말이 통째로 맞아야 한다. 숫자만으로는 맞추지 않는다.
    if (word.first() < '\u0080') {
        val matches = word.any { it.isLetter() } && nameWords.any { it.removeSuffix("s") == word.removeSuffix("s") }
        return if (matches) word.length else 0
    }
    val bare = word.replace(PARTICLE, "").ifEmpty { word }
    return when {
        word in nameWords -> word.length
        bare in nameWords || (bare.length >= 2 && bare in nameWords.joinToString("")) -> bare.length
        else -> nameWords.filter { it.length >= 2 && it.first() >= '\u0080' && it in word }.maxOfOrNull { it.length } ?: 0
    }
}

/** 물어본 기간의 일정과 이름이 맞는 일정. 둘 다 없이 일정만 물었으면 다음 일정 몇 개다. */
fun pickEvents(
    events: List<CalendarEventResDto>,
    question: LifeQuestion,
    today: LocalDate,
): List<CalendarEventResDto> {
    val named =
        matchByName(question.text, events) { it.title }
            .sortedBy { abs(ChronoUnit.DAYS.between(today, it.startAt.toKstDate())) }
            .take(MAX_NAMED_EVENTS)
    val period = question.period
    return when {
        period != null -> {
            val inPeriod = events.filter { period.overlaps(it.startAt.toKstDate(), it.endAt.toKstDate()) }
            (matchByName(question.text, inPeriod) { it.title } + named + inPeriod).distinct().take(MAX_FOUND_EVENTS)
        }
        named.isNotEmpty() -> named
        question.asksSchedule -> events.filter { it.startAt.toKstDate() > today }.sortedBy { it.startAt }.take(MAX_NEXT_EVENTS)
        else -> emptyList()
    }
}

/** 이름이 맞는 구매와, 산 것을 물었으면 물어본 기간의 구매. [purchases]는 최근 것부터다. */
fun pickPurchases(
    purchases: List<PurchaseResDto>,
    question: LifeQuestion,
): List<PurchaseResDto> {
    val period = question.period.takeIf { question.asksPurchase }
    val inPeriod = if (period == null) emptyList() else purchases.filter { period.overlaps(it.purchasedAt.toKstDate()) }
    return (matchByName(question.text, purchases) { it.name }.take(MAX_FOUND_PURCHASES) + inPeriod).distinct().take(MAX_FOUND_PURCHASES)
}

fun pickRoutines(
    routines: List<RoutineResDto>,
    question: LifeQuestion,
): List<RoutineResDto> = matchByName(question.text, routines) { it.name }.take(MAX_FOUND_COMPLETIONS)

/** 만드는 법을 물었고 요리 이름이 맞는 가족 레시피의 제목. */
fun pickRecipeTitles(
    titles: List<String>,
    question: LifeQuestion,
): List<String> =
    if (question.asksCooking) {
        matchByName(question.text.replace(RECIPE_COMMON, " "), titles, MIN_RECIPE_MATCH) { it.replace(RECIPE_COMMON, " ") }
            .distinct()
            .take(MAX_FOUND_RECIPES)
    } else {
        emptyList()
    }

fun toLifePurchases(purchases: List<PurchaseResDto>): List<LifePurchase> =
    purchases.mapNotNull { purchase ->
        toLifeText(purchase.name)?.let { LifePurchase(name = it, purchasedOn = purchase.purchasedAt.toKstDate()) }
    }

fun toLifeCompletions(routines: List<RoutineResDto>): List<LifeCompletion> =
    routines.mapNotNull { routine ->
        toLifeText(routine.name)?.let { LifeCompletion(title = it, lastDoneOn = routine.lastCompletedAt?.toKstDate()) }
    }

fun toLifeRecipes(recipes: List<FamilyRecipeResDto>): List<LifeRecipe> = recipes.mapNotNull { it.toLifeRecipe() }

fun FamilyRecipeResDto.toLifeRecipe(): LifeRecipe? {
    val content = listOfNotNull(cookMinutes?.let { "조리 시간 ${it}분" }, body).joinToString(" ")
    return LifeRecipe(
        title = toLifeText(title) ?: return null,
        content = toLifeText(content, MAX_RECIPE_CONTENT).orEmpty(),
        ingredients =
            ingredients
                .mapNotNull { toLifeText(listOfNotNull(it.name, it.quantity).joinToString(" "), MAX_RECIPE_INGREDIENT) }
                .take(MAX_RECIPE_INGREDIENTS),
        steps = steps.mapNotNull { toLifeText(it, MAX_RECIPE_STEP) }.take(MAX_RECIPE_STEPS),
        truncated =
            content.length > MAX_RECIPE_CONTENT ||
                ingredients.size > MAX_RECIPE_INGREDIENTS ||
                steps.size > MAX_RECIPE_STEPS ||
                steps.any { it.length > MAX_RECIPE_STEP },
    )
}

/** 하나도 찾지 않았으면 null이다. */
fun LifeLookup.orNullIfUnused(): LifeLookup? = takeIf { listOf(events, purchases, completions, recipes, records).any { it != null } }
