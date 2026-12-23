package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.ai.call.AiCallMemo
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.shopping.OwnedItemResDto
import com.cklob.momishere.domain.shopping.ShoppingItemResDto
import com.cklob.momishere.global.ai.client.models.LifeCall
import com.cklob.momishere.global.ai.client.models.LifeContext
import com.cklob.momishere.global.ai.client.models.LifeEvent
import com.cklob.momishere.global.ai.client.models.LifePantryItem
import com.cklob.momishere.global.ai.client.models.LifeTask
import com.cklob.momishere.global.ai.client.models.LifeWeather
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 오늘을 포함해 이만큼의 일정을 넣는다. */
const val UPCOMING_DAYS = 7L

// 프롬프트가 커지지 않게 하는 상한이다. AI 서비스 LifeContext의 상한보다 작아야 한다.
private const val MAX_EVENTS = 20
private const val MAX_TASKS = 20
private const val MAX_SHOPPING = 30
private const val MAX_PANTRY = 30
private const val MAX_RECIPES = 20
private const val MAX_TEXT_LENGTH = 60

val KST: ZoneId = ZoneId.of("Asia/Seoul")
private val BLANKS = Regex("\\s+")

/** 한 줄로 펴고 [maxLength]자에서 자른다. 이모지가 반으로 잘리지 않게 코드 포인트로 센다. 남는 글자가 없으면 null이다. */
fun toLifeText(
    text: String,
    maxLength: Int = MAX_TEXT_LENGTH,
): String? {
    val line = text.replace(BLANKS, " ").trim()
    if (line.isEmpty()) return null
    val end = line.offsetByCodePoints(0, minOf(maxLength, line.codePointCount(0, line.length)))
    return line.substring(0, end)
}

fun toLifeEvents(events: List<CalendarEventResDto>): List<LifeEvent> =
    events
        .sortedBy { it.startAt }
        .mapNotNull { event ->
            toLifeText(event.title)?.let {
                LifeEvent(
                    title = it,
                    start = event.startAt.atZone(KST).toOffsetDateTime(),
                    end = event.endAt.atZone(KST).toOffsetDateTime(),
                )
            }
        }.take(MAX_EVENTS)

/** 밀린 것과 급한 것부터 넣는다. */
fun toLifeTasks(
    routines: List<RoutineResDto>,
    now: Instant,
): List<LifeTask> =
    routines
        .sortedWith(compareBy(nullsLast()) { it.nextDueAt })
        .mapNotNull { routine ->
            toLifeText(routine.name)?.let {
                LifeTask(
                    title = it,
                    dueOn = routine.nextDueAt?.toKstDate(),
                    doneToday = routine.lastCompletedAt?.toKstDate() == now.toKstDate(),
                )
            }
        }.take(MAX_TASKS)

/** 아직 사지 않은 것만 수량과 함께 넣는다. */
fun toShoppingNames(items: List<ShoppingItemResDto>): List<String> =
    items
        .filterNot { it.checked }
        .mapNotNull { toLifeText(listOfNotNull(it.name, it.quantity).joinToString(" ")) }
        .take(MAX_SHOPPING)

/** 유통기한이 가까운 것부터 넣는다. */
fun toLifePantry(items: List<OwnedItemResDto>): List<LifePantryItem> =
    items
        .sortedWith(compareBy(nullsLast()) { it.expiresOn })
        .mapNotNull { item -> toLifeText(item.name)?.let { LifePantryItem(name = it, expiresOn = item.expiresOn) } }
        .take(MAX_PANTRY)

fun toRecipeTitles(titles: List<String>): List<String> = titles.mapNotNull(::toLifeText).distinct().take(MAX_RECIPES)

fun WeatherForecast.toLifeWeather() = LifeWeather(summary = summary, temperature = BigDecimal.valueOf(temperatureCelsius))

fun AiCallMemo.toLifeCall() = LifeCall(calledOn = createdAt.toKstDate(), summary = summary.orEmpty(), decisions = decisions)

/**
 * 회원의 개인 정보가 들어 있는지. 날씨만 있으면 아니다. 이런 정보를 보고 만든 답변은 가족에게 보내지 않는다.
 * 일정이나 할 일이 없다는 것도 개인 정보지만, 목록이 모두 비어 있으면 답변에 새로 드러날 내용이 없다고 본다.
 * 질문을 보고 더 찾았으면 찾지 못했어도 개인 정보로 본다. 답변이 회원의 기록을 말한다.
 */
fun LifeContext.isPersonal(): Boolean =
    lookup != null || listOf(events, tasks, shopping, pantry, recipes, recentCalls, memories).any { !it.isNullOrEmpty() }

fun Instant.toKstDate(): LocalDate = atZone(KST).toLocalDate()
