package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.ai.call.CallMemoService
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.knowhow.family.ApprovalStatus
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeKind
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.knowhow.family.QueryFamilyRecipeReqDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.global.ai.client.models.LifeContext
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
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
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun build(memberId: Long): LifeContext {
        val now = clock.instant()
        val weather = CompletableFuture.supplyAsync { part("weather") { calendarService.getWeather(memberId) } }
        val calendar = part("calendar") { calendarService.getUpcomingEvents(memberId, UPCOMING_DAYS) }
        return LifeContext(
            calendarConnected = calendar?.calendarIntegrated,
            events = calendar?.takeIf { it.calendarIntegrated }?.let { toLifeEvents(it.events) },
            tasks = part("tasks") { toLifeTasks(routineService.listRoutines(memberId), now) },
            shopping = part("shopping") { toShoppingNames(shoppingService.listItems(memberId)) },
            pantry = part("pantry") { toLifePantry(shoppingService.listOwnedItems(memberId)) },
            recipes =
                part("recipes") {
                    val query = QueryFamilyRecipeReqDto(kind = FamilyRecipeKind.RECIPE, status = ApprovalStatus.APPROVED)
                    toRecipeTitles(familyRecipeService.query(memberId, query))
                },
            recentCalls = part("calls") { callMemoService.findRecent(memberId).map { it.toLifeCall() }.ifEmpty { null } },
            weather = weather.completeOnTimeout(null, WEATHER_WAIT_SECONDS, TimeUnit.SECONDS).join()?.toLifeWeather(),
        )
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
