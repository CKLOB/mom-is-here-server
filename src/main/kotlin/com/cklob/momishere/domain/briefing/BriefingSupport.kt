package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.global.ai.client.models.BriefingRequest
import com.cklob.momishere.global.ai.client.models.Weather
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat
import com.cklob.momishere.global.ai.client.models.BriefingItem as AiBriefingItem

/** 예정일이 이미 지났으면 HIGH, 아직 오늘 안이면 MEDIUM. */
fun routinePriority(
    nextDueAt: Instant,
    now: Instant,
): BriefingPriority = if (nextDueAt.isBefore(now)) BriefingPriority.HIGH else BriefingPriority.MEDIUM

fun routineReason(
    routineName: String,
    nextDueAt: Instant,
    now: Instant,
    language: MemberLanguage = MemberLanguage.KO,
): String {
    val overdue = nextDueAt.isBefore(now)
    return when (language) {
        MemberLanguage.KO -> if (overdue) "$routineName 할 때를 놓쳤어요." else "$routineName 할 때가 오늘이에요."
        MemberLanguage.EN -> if (overdue) "You missed $routineName." else "$routineName is due today."
        MemberLanguage.JA -> if (overdue) "${routineName}の予定を過ぎました。" else "今日は${routineName}の日です。"
    }
}

fun calendarReason(
    eventTitle: String,
    language: MemberLanguage = MemberLanguage.KO,
): String =
    when (language) {
        MemberLanguage.KO -> "오늘 일정이 있어요: $eventTitle"
        MemberLanguage.EN -> "Today's event: $eventTitle"
        MemberLanguage.JA -> "今日の予定があります: $eventTitle"
    }

fun todayWeatherTitle(language: MemberLanguage = MemberLanguage.KO): String =
    when (language) {
        MemberLanguage.KO -> "오늘 날씨"
        MemberLanguage.EN -> "Today's Weather"
        MemberLanguage.JA -> "今日の天気"
    }

fun weatherReason(
    forecast: WeatherForecast,
    language: MemberLanguage = MemberLanguage.KO,
): String =
    when (language) {
        MemberLanguage.KO -> "오늘 날씨: ${forecast.summary}, ${forecast.temperatureCelsius}°C"
        MemberLanguage.EN -> "Today's weather: ${forecast.summary}, ${forecast.temperatureCelsius}°C"
        MemberLanguage.JA -> "今日の天気: ${forecast.summary}、${forecast.temperatureCelsius}°C"
    }

/** 남은 할 일로 만든 기본 요약. 앞의 [SUMMARY_TITLES]개만 이름을 말하고, 남은 일이 없으면 null이다. */
fun defaultSummary(
    titles: List<String>,
    style: AiStyle,
    language: MemberLanguage = MemberLanguage.KO,
): String? {
    if (titles.isEmpty()) return null
    val count = titles.size
    val more = count - SUMMARY_TITLES
    val names = titles.take(SUMMARY_TITLES)
    return when (language) {
        MemberLanguage.KO -> {
            val tasks = names.joinToString(", ") + if (more > 0) " 외 ${more}개" else ""
            when (style) {
                AiStyle.GENTLE -> "오늘은 $tasks 챙기면 돼요. 천천히 해도 괜찮아요."
                AiStyle.METICULOUS -> "오늘 챙길 것은 ${count}개예요: $tasks. 하나씩 확인해요."
                AiStyle.CHEERFUL -> "오늘은 $tasks 챙기는 날이에요! 가볍게 시작해 봐요!"
                AiStyle.PRACTICAL -> "오늘 할 일: $tasks"
            }
        }
        MemberLanguage.EN -> {
            val tasks = names.joinToString(", ") + if (more > 0) " and $more more" else ""
            when (style) {
                AiStyle.GENTLE -> "For today, just take care of $tasks. There's no rush."
                AiStyle.METICULOUS -> "Things to check today ($count): $tasks. Take them one by one."
                AiStyle.CHEERFUL -> "On today's list: $tasks! You've got this!"
                AiStyle.PRACTICAL -> "To do today: $tasks"
            }
        }
        MemberLanguage.JA -> {
            val tasks = names.joinToString("、") + if (more > 0) " ほか${more}件" else ""
            when (style) {
                AiStyle.GENTLE -> "今日は${tasks}だけ確認すれば大丈夫です。ゆっくりで構いません。"
                AiStyle.METICULOUS -> "今日の確認は${count}件です: $tasks。一つずつ確認しましょう。"
                AiStyle.CHEERFUL -> "今日は${tasks}の日です！気軽に始めましょう！"
                AiStyle.PRACTICAL -> "今日やること: $tasks"
            }
        }
    }
}

private const val SUMMARY_TITLES = 2

fun allDoneSummary(language: MemberLanguage = MemberLanguage.KO): String =
    when (language) {
        MemberLanguage.KO -> "오늘 할 일을 모두 마쳤어요."
        MemberLanguage.EN -> "Everything for today is done."
        MemberLanguage.JA -> "今日やることはすべて終わりました。"
    }

/** AI 요약의 근거가 된 값들의 SHA-256. 하나라도 바뀌면 값이 달라진다. */
fun summaryBasis(
    dueRoutines: List<RoutineResDto>,
    events: List<CalendarEventResDto>,
    language: MemberLanguage,
    style: AiStyle,
): String {
    val lines =
        listOf(language.name, style.name) +
            dueRoutines.map { "R${it.id} ${it.name}" }.sorted() +
            events.map { "E${it.id} ${it.startAt} ${it.endAt} ${it.title}" }.sorted()
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(lines.joinToString("\n").toByteArray()))
}

/** 제목을 견줄 때 쓰는 값. AI 서비스처럼 공백과 대소문자를 무시한다. */
fun titleKey(title: String): String = title.replace(Regex("\\s+"), "").lowercase()

/** 일정 충돌 항목이 말하는 두 일정이 아직 겹치는지. AI가 충돌 항목 제목에 두 일정의 제목을 그대로 넣는다. */
fun hasConflict(
    itemTitle: String,
    events: List<CalendarEventResDto>,
): Boolean {
    val mentioned = events.filter { it.title in itemTitle }
    return mentioned.withIndex().any { (i, a) ->
        mentioned.drop(i + 1).any { b ->
            a.startAt == b.startAt || (a.startAt.isBefore(b.endAt) && b.startAt.isBefore(a.endAt))
        }
    }
}

fun AiStyle.toBriefingStyle() =
    when (this) {
        AiStyle.GENTLE -> BriefingRequest.Style.GENTLE
        AiStyle.METICULOUS -> BriefingRequest.Style.THOROUGH
        AiStyle.CHEERFUL -> BriefingRequest.Style.CHEERFUL
        AiStyle.PRACTICAL -> BriefingRequest.Style.PRACTICAL
    }

/** 요약 문구에서 대표 날씨를 고른다. 모르는 문구는 틀린 값을 보내지 않도록 null이다. */
fun WeatherForecast.toAiWeather(): Weather? {
    val lower = summary.lowercase()
    val condition =
        when {
            "눈" in summary || "snow" in lower || "雪" in summary -> Weather.Condition.SNOW
            "비" in summary || "소나기" in summary || "rain" in lower || "shower" in lower || "雨" in summary -> Weather.Condition.RAIN
            "흐림" in summary || "구름" in summary || "cloud" in lower || "曇" in summary -> Weather.Condition.CLOUDY
            "맑" in summary || "clear" in lower || "晴" in summary -> Weather.Condition.CLEAR
            else -> return null
        }
    val temperature = temperatureCelsius.toBigDecimal()
    return Weather(condition = condition, tempMin = temperature, tempMax = temperature)
}

fun AiBriefingItem.toBriefingPriority() =
    when (priority) {
        AiBriefingItem.Priority._1 -> BriefingPriority.HIGH
        AiBriefingItem.Priority._2 -> BriefingPriority.MEDIUM
        AiBriefingItem.Priority._3 -> BriefingPriority.LOW
    }
