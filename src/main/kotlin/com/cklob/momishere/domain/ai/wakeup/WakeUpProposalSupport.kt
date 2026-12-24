package com.cklob.momishere.domain.ai.wakeup

import com.cklob.momishere.domain.ai.action.toKstTime
import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.auth.MemberLanguage
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

private val WAKE_BEFORE: Duration = Duration.ofHours(2)
private const val STEP_SECONDS = 300L

/** 깨울 시각. 일정 두 시간 전을 5분 단위로 내린다. 전날이거나 정오부터면 깨울 일이 아니라서 null이다. */
fun wakeUpTime(startAt: Instant): Instant? {
    val seconds = (startAt - WAKE_BEFORE).epochSecond
    val wakeAt = Instant.ofEpochSecond(seconds - Math.floorMod(seconds, STEP_SECONDS))
    return wakeAt.takeIf { it.toKstDate() == startAt.toKstDate() && it.toKstTime() < LocalTime.NOON }
}

fun wakeUpMessage(
    title: String,
    startAt: Instant,
    wakeAt: Instant,
    now: Instant,
    language: MemberLanguage,
): String {
    val today = startAt.toKstDate() == now.toKstDate()
    val start = startAt.toKstTime()
    val wake = wakeAt.toKstTime()
    return when (language) {
        MemberLanguage.KO -> "${if (today) "오늘" else "내일"} ${start}에 '$title' 일정이 있어요. ${wake}에 깨워 줄까요?"
        MemberLanguage.EN -> "You have '$title' at $start ${if (today) "today" else "tomorrow"}. Shall I wake you up at $wake?"
        MemberLanguage.JA -> "${if (today) "今日" else "明日"}${start}に「$title」の予定があります。${wake}に起こしましょうか？"
    }
}
