package com.cklob.momishere.domain.dailycare

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.bill.BillResDto
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.routine.RoutineCount
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private const val MAX_NAMES = 3
private val HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm")

data class MorningContent(
    val events: List<CalendarEventResDto>,
    val tasks: List<String>,
    val bills: List<BillResDto>,
    val weather: WeatherForecast?,
)

/** 넣을 것이 하나도 없으면 null이다. AI를 부르지 않아 회원 수만큼 호출이 늘지 않는다. */
fun morningMessage(
    content: MorningContent,
    today: LocalDate,
    zone: ZoneId,
    language: MemberLanguage,
): String? {
    val lines =
        buildList {
            content.weather?.let { add("${it.summary} ${it.temperatureCelsius}°C") }
            if (content.events.isNotEmpty()) {
                val names = content.events.sortedBy { it.startAt }.map { eventLabel(it, today, zone) }
                add(countLine(language, "일정", "Events", "予定", names))
            }
            if (content.tasks.isNotEmpty()) add(countLine(language, "할 일", "To do", "やること", content.tasks))
            content.bills.forEach { add(billLine(it, today, language)) }
        }
    if (lines.isEmpty()) return null
    val greeting =
        when (language) {
            MemberLanguage.KO -> "좋은 아침이에요!"
            MemberLanguage.EN -> "Good morning!"
            MemberLanguage.JA -> "おはようございます！"
        }
    return (listOf(greeting) + lines).joinToString("\n")
}

/** 종일 일정(예전 앱은 표시 없이 0시 시작으로 보낸다)과 어제부터 이어진 일정에는 시각을 적지 않는다. */
private fun eventLabel(
    event: CalendarEventResDto,
    today: LocalDate,
    zone: ZoneId,
): String {
    val start = event.startAt.atZone(zone)
    val time = start.toLocalTime()
    return if (event.allDay ||
        time == LocalTime.MIDNIGHT ||
        start.toLocalDate() != today
    ) {
        event.title
    } else {
        "${time.format(HOUR_MINUTE)} ${event.title}"
    }
}

private fun countLine(
    language: MemberLanguage,
    ko: String,
    en: String,
    ja: String,
    names: List<String>,
): String =
    when (language) {
        MemberLanguage.KO -> "$ko ${names.size}개: ${joinNames(names, language)}"
        MemberLanguage.EN -> "$en (${names.size}): ${joinNames(names, language)}"
        MemberLanguage.JA -> "$ja${names.size}件: ${joinNames(names, language)}"
    }

private fun joinNames(
    names: List<String>,
    language: MemberLanguage,
): String {
    val rest = names.size - MAX_NAMES
    val shown = names.take(MAX_NAMES).joinToString(", ")
    if (rest <= 0) return shown
    return when (language) {
        MemberLanguage.KO -> "$shown 외 ${rest}개"
        MemberLanguage.EN -> "$shown and $rest more"
        MemberLanguage.JA -> "$shown ほか${rest}件"
    }
}

private fun billLine(
    bill: BillResDto,
    today: LocalDate,
    language: MemberLanguage,
): String {
    val days = ChronoUnit.DAYS.between(today, bill.nextDueOn)
    return when (language) {
        MemberLanguage.KO -> if (days == 0L) "오늘 ${bill.name} 내는 날이에요" else "${bill.name} 내는 날까지 ${days}일 남았어요"
        MemberLanguage.EN -> if (days == 0L) "${bill.name} is due today" else "${bill.name} is due in $days day(s)"
        MemberLanguage.JA -> if (days == 0L) "今日は${bill.name}の支払日です" else "${bill.name}の支払日まであと${days}日です"
    }
}

/** names는 오늘까지인 것과 내일까지인 것을 나눠 받는다. */
fun expiryMessage(
    today: List<String>,
    tomorrow: List<String>,
    recipeTitle: String?,
    language: MemberLanguage,
): String {
    val lines =
        buildList {
            if (today.isNotEmpty()) {
                val names = joinNames(today, language)
                add(
                    when (language) {
                        MemberLanguage.KO -> "오늘까지 먹어야 해요: $names"
                        MemberLanguage.EN -> "Use today: $names"
                        MemberLanguage.JA -> "今日が期限です: $names"
                    },
                )
            }
            if (tomorrow.isNotEmpty()) {
                val names = joinNames(tomorrow, language)
                add(
                    when (language) {
                        MemberLanguage.KO -> "내일까지예요: $names"
                        MemberLanguage.EN -> "Use by tomorrow: $names"
                        MemberLanguage.JA -> "明日が期限です: $names"
                    },
                )
            }
            recipeTitle?.let {
                add(
                    when (language) {
                        MemberLanguage.KO -> "우리 집 레시피 '$it' 어때요?"
                        MemberLanguage.EN -> "How about your family recipe \"$it\"?"
                        MemberLanguage.JA -> "わが家のレシピ「$it」はいかがですか？"
                    },
                )
            }
        }
    return lines.joinToString("\n")
}

fun weeklyMessage(
    counts: List<RoutineCount>,
    language: MemberLanguage,
): String {
    val total = counts.sumOf { it.count }
    val shown = counts.take(MAX_NAMES)
    return when (language) {
        MemberLanguage.KO ->
            "이번 주에 집안일을 ${total}번 했어요: ${shown.joinToString(", ") { "${it.name} ${it.count}번" }}\n혼자서도 잘 챙겼네요. 수고했어요!"
        MemberLanguage.EN ->
            "Chores done this week: $total (${shown.joinToString(
                ", ",
            ) { "${it.name} ×${it.count}" }})\nYou took good care of things. Well done!"
        MemberLanguage.JA ->
            "今週の家事は${total}回でした: ${shown.joinToString(", ") { "${it.name} ${it.count}回" }}\nひとりでもよく頑張りました。お疲れさま！"
    }
}

fun wellbeingMessage(
    name: String?,
    language: MemberLanguage,
): String =
    when (language) {
        MemberLanguage.KO -> "${name?.let { "${it}님이" } ?: "자녀가"} 오늘 잘 지낸다고 전했어요."
        MemberLanguage.EN -> "${name ?: "Your child"} says they're doing well today."
        MemberLanguage.JA -> "${name?.let { "${it}さん" } ?: "お子さん"}から「今日も元気です」と届きました。"
    }
