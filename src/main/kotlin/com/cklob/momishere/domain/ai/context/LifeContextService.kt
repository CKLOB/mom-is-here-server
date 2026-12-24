package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.ai.call.CallMemoService
import com.cklob.momishere.domain.ai.memory.MemoryService
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.global.ai.client.models.LifeContext
import com.cklob.momishere.global.ai.client.models.LifeEvent
import com.cklob.momishere.global.ai.client.models.LifeLookup
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

// 날씨 제공자가 느려도 답변과 통화 시작을 이만큼만 늦춘다. 늦게 온 날씨는 캐시에 남아 다음에 쓴다.
private const val WEATHER_WAIT_SECONDS = 2L

/**
 * 채팅과 AI 통화가 함께 쓰는 회원 본인의 생활 정보를 모은다. 상대가 부모 클론이나 사용자 지정 페르소나여도 요청한 회원의 것만 쓴다.
 *
 * 날씨와 AI 서비스를 부르므로 트랜잭션 밖에서 호출한다. 한 부분이 실패하면 그 부분만 null(확인 못 함)로 둔다.
 */
@Service
class LifeContextService(
    private val calendarService: CalendarService,
    private val routineService: RoutineService,
    private val shoppingService: ShoppingService,
    private val familyRecipeService: FamilyRecipeService,
    private val callMemoService: CallMemoService,
    private val memoryService: MemoryService,
    private val lifeRecordService: LifeRecordService,
    private val recordsProperties: AiRecordsProperties,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * [usableCloneId]는 이번 대화에 실제로 쓰는 부모 클론이다. 쓰지 않으면 null이다.
     * [question]이 있으면 미리 넣는 정보에 없는 기록을 그 질문에 필요한 만큼만 더 찾는다 (ADR 0024). 통화는 시작할 때 질문을 몰라 넘기지 않는다.
     * 본문까지 넣은 가족 레시피와 지난 통화 요약의 근거인 가족 글의 ID는 [familyItemIds]에 담는다. AI 요청에는 ID가 없어 답변의 근거로 남기려면 따로 받아야 한다.
     */
    fun build(
        memberId: Long,
        usableCloneId: Long?,
        question: String? = null,
        previousQuestion: String? = null,
        familyItemIds: MutableSet<Long> = mutableSetOf(),
    ): LifeContext {
        val now = clock.instant()
        val weather = CompletableFuture.supplyAsync { part("weather") { calendarService.getWeather(memberId) } }
        val calendar = part("calendar") { calendarService.getUpcomingEvents(memberId, UPCOMING_DAYS) }
        val routines = part("tasks") { routineService.listRoutines(memberId) }
        val recipeTitles = part("recipes") { familyRecipeService.findTitlesForAi(memberId) }
        return LifeContext(
            calendarConnected = calendar?.calendarIntegrated,
            events =
                calendar?.takeIf { it.calendarIntegrated != false }?.let { upcoming ->
                    toLifeEvents(upcoming.events.filter { it.completedAt == null })
                },
            tasks = routines?.let { toLifeTasks(it, now) },
            shopping = part("shopping") { toShoppingNames(shoppingService.listItems(memberId)) },
            pantry = part("pantry") { toLifePantry(shoppingService.listOwnedItems(memberId)) },
            recipes = recipeTitles?.let(::toRecipeTitles),
            recentCalls =
                part("calls") {
                    val memos = callMemoService.findRecent(memberId, usableCloneId)
                    familyItemIds += memos.flatMap { it.familyItemIds.orEmpty() }
                    memos.map { it.toLifeCall() }.ifEmpty { null }
                },
            memories = part("memories") { memoryService.listForAi(memberId).ifEmpty { null } },
            weather = weather.completeOnTimeout(null, WEATHER_WAIT_SECONDS, TimeUnit.SECONDS).join()?.toLifeWeather(),
            lookup =
                question?.let {
                    val today = now.toKstDate()
                    lookUp(
                        memberId,
                        LifeQuestion(it, previousQuestion, today),
                        today,
                        { routines.orEmpty() },
                        { recipeTitles.orEmpty() },
                        familyItemIds,
                    )
                },
        )
    }

    /** [question]에 필요한 기록만 찾는다. 통화 중에 쓴다. 찾을 것이 없으면 null이고, 그때는 거의 조회하지 않는다. */
    fun lookUp(
        memberId: Long,
        question: String,
        previousQuestion: String?,
        familyItemIds: MutableSet<Long> = mutableSetOf(),
    ): LifeLookup? {
        val today = clock.instant().toKstDate()
        return lookUp(
            memberId,
            LifeQuestion(question, previousQuestion, today),
            today,
            { part("tasks") { routineService.listRoutines(memberId) }.orEmpty() },
            { part("recipes") { familyRecipeService.findTitlesForAi(memberId) }.orEmpty() },
            familyItemIds,
        )
    }

    private fun lookUp(
        memberId: Long,
        question: LifeQuestion,
        today: LocalDate,
        routines: () -> List<RoutineResDto>,
        recipeTitles: () -> List<String>,
        familyItemIds: MutableSet<Long>,
    ): LifeLookup? {
        val asks = if (recordsProperties.enabled) findRecordAsks(question.text) else emptyList()
        val records =
            asks
                .mapNotNull { ask -> part("lookup ${ask.topic}") { lifeRecordService.find(memberId, ask, question) } }
                .ifEmpty { null }
        if (records.orEmpty().any { it.byOthers == true }) familyItemIds += UNTRACKED_FAMILY_ITEM_ID
        val titles = if (question.asksCooking) pickRecipeTitles(recipeTitles(), question) else emptyList()
        val recipes =
            titles.takeIf { it.isNotEmpty() }?.let {
                part("lookup recipes") {
                    val found = familyRecipeService.findForAi(memberId, it).take(MAX_FOUND_RECIPES)
                    familyItemIds += found.map { recipe -> recipe.id }
                    toLifeRecipes(found)
                }
            }
        // "지난주 소식 뭐 있었어?"의 기간은 소식의 기간이다. 묻지 않은 일정을 보내지 않는다.
        val asksOnlyRecords = asks.any { !it.nameOnly } && !question.asksSchedule && !question.asksPurchase
        if (!question.asksRecord || asksOnlyRecords) return LifeLookup(recipes = recipes, records = records).orNullIfUnused()

        val events = part("lookup events") { findEvents(memberId, question, today) }
        val purchases = part("lookup purchases") { toLifePurchases(pickPurchases(shoppingService.findPurchases(memberId), question)) }
        val completions = toLifeCompletions(pickRoutines(routines(), question))
        // 아무것도 없으면 분명히 물어본 쪽만 '찾지 못함'으로 알린다. "이불은 언제 빨아?" 같은 생활 질문에는 알리지 않는다.
        val nothing =
            events.isNullOrEmpty() && purchases.isNullOrEmpty() && completions.isEmpty() && recipes.isNullOrEmpty() && records == null
        return LifeLookup(
            events = events?.takeIf { it.isNotEmpty() || (nothing && question.asksEvents && !question.asksPurchase) },
            purchases = purchases?.takeIf { it.isNotEmpty() || (nothing && question.asksPurchase) },
            completions = completions.ifEmpty { null },
            recipes = recipes,
            records = records,
        ).orNullIfUnused()
    }

    /**
     * 캘린더 화면처럼 앞뒤 1년에서 찾는다. 더 먼 날짜를 물었으면 그날까지 넓힌다. AI에 쓸 수 있는 일정이 없는 회원이면 null이다.
     * AI에는 완료했다고 알릴 값이 없다. 오늘부터의 일정 중 완료한 것은 남은 일로 말하지 않게 빼고, 지난 일정은 기록이라 남긴다.
     */
    private fun findEvents(
        memberId: Long,
        question: LifeQuestion,
        today: LocalDate,
    ): List<LifeEvent>? {
        val from = minOf(today.minusYears(1), question.period?.from ?: today)
        val to = maxOf(today.plusYears(1), question.period?.to ?: today)
        return calendarService
            .findEvents(memberId, from.atStartOfDay(KST).toInstant(), to.plusDays(1).atStartOfDay(KST).toInstant())
            ?.filter { it.completedAt == null || it.startAt.toKstDate() < today }
            ?.let { toLifeEvents(pickEvents(it, question, today)) }
    }

    // 일정 제목 같은 내용이 로그에 남지 않게 예외 종류만 적는다.
    private fun <T> part(
        name: String,
        load: () -> T?,
    ): T? =
        try {
            load()
        } catch (e: Exception) {
            log.warn("AI life context part failed part={} error={}", name, e.javaClass.simpleName)
            null
        }
}
