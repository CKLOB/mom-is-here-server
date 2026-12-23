package com.cklob.momishere.domain.lifepattern

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.shopping.RepurchaseCandidate
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LifePatternSupportTest {
    private val zone = ZoneId.of("Asia/Seoul")

    @Test
    fun `같은 요일과 시간대에 몰리면 둘 다 알려준다`() {
        val habit = habit("2026-12-05T09:00", "2026-12-12T10:00", "2026-12-19T11:59", "2026-12-22T20:00")

        assertEquals(AnalysisStatus.READY, habit.status)
        assertEquals(DayOfWeek.SATURDAY, habit.weekday)
        assertEquals(TimeOfDay.MORNING, habit.timeOfDay)
        assertEquals(3, habit.matchCount)
        assertEquals(4, habit.recordCount)
        assertEquals("빨래, 주로 토요일 오전에 해요.", habit.message)
    }

    @Test
    fun `요일이나 시간대 하나만 뚜렷하면 그것만 알려준다`() {
        val evening = habit("2026-12-14T20:00", "2026-12-15T21:00", "2026-12-16T19:00", "2026-12-17T23:59")
        assertNull(evening.weekday)
        assertEquals(TimeOfDay.EVENING, evening.timeOfDay)

        val saturday = habit("2026-11-28T01:00", "2026-12-05T09:00", "2026-12-12T13:00", "2026-12-19T20:00")
        assertEquals(DayOfWeek.SATURDAY, saturday.weekday)
        assertNull(saturday.timeOfDay)
    }

    @Test
    fun `기록이 모자라거나 뚜렷하지 않으면 추측하지 않는다`() {
        val few = habit("2026-12-05T09:00", "2026-12-12T09:00", "2026-12-19T09:00", "2026-12-19T09:05")
        assertEquals(AnalysisStatus.NOT_ENOUGH_RECORDS, few.status)
        assertEquals(3, few.recordCount)
        assertEquals("기록이 1번 더 쌓이면 주로 하는 때를 알려 드릴게요.", few.message)

        val scattered = habit("2026-12-14T01:00", "2026-12-15T09:00", "2026-12-16T13:00", "2026-12-17T20:00")
        assertEquals(AnalysisStatus.NO_CLEAR_PATTERN, scattered.status)
        assertNull(scattered.message)
    }

    @Test
    fun `종일 일정은 세지 않는다`() {
        val counts =
            countTimedEvents(
                listOf("2026-12-23T10:00", "2026-12-24T00:00", "2026-12-24T00:30", "2026-12-24T23:00", "2026-12-25T09:00").map(::at),
                LocalDate.of(2026, 12, 23),
                zone,
            )

        assertEquals(EventCounts(today = 1, tomorrow = 2), counts)
    }

    @Test
    fun `주간 문구는 지난주보다 많을 때만 견주고 적으면 말하지 않는다`() {
        assertEquals("이번 주에 집안일을 5번 했어요. 지난주 이맘때보다 2번 많아요.", weeklySummaryMessage(5, 3, MemberLanguage.KO))
        assertEquals("이번 주에 집안일을 2번 했어요.", weeklySummaryMessage(2, 5, MemberLanguage.KO))
        assertEquals("이번 주에 집안일을 5번 했어요.", weeklySummaryMessage(5, 0, MemberLanguage.KO))
        assertEquals("Chores done this week: 5. That's 2 more than this time last week.", weeklySummaryMessage(5, 3, MemberLanguage.EN))
        assertEquals("今週の家事は5回です。先週の今ごろより2回多いです。", weeklySummaryMessage(5, 3, MemberLanguage.JA))
    }

    @Test
    fun `요일과 시간대 문구는 회원 언어를 따른다`() {
        val saturdays = listOf("2026-11-28T09:00", "2026-12-05T09:00", "2026-12-12T09:00", "2026-12-19T09:00").map(::at)

        assertEquals("Laundry: usually on Saturday in the morning.", analyzeHabit("Laundry", saturdays, zone, MemberLanguage.EN).message)
        assertEquals("洗濯、たいてい土曜日の午前にしています。", analyzeHabit("洗濯", saturdays, zone, MemberLanguage.JA).message)
    }

    @Test
    fun `다시 살 때 문구는 회원 언어를 따르고 후보가 없으면 제안하지 않는다`() {
        fun suggest(language: MemberLanguage) = suggestRepurchase(listOf(RepurchaseCandidate(7L, "Milk", 4, 7, 8)), language)

        assertEquals("Milk: last bought 8 day(s) ago. Add it to your shopping list?", suggest(MemberLanguage.EN)?.message)
        assertEquals("Based on your last 4 purchases, usually 7 day(s) apart.", suggest(MemberLanguage.EN)?.reason)
        assertEquals("Milk、前に買ってから8日たちました。買い物リストに入れますか？", suggest(MemberLanguage.JA)?.message)
        assertEquals("最近の購入4回をもとにしています。だいたい7日ごとに買っています。", suggest(MemberLanguage.JA)?.reason)
        assertNull(suggestRepurchase(emptyList(), MemberLanguage.KO))
    }

    private fun habit(vararg completedAt: String) = analyzeHabit("빨래", completedAt.map(::at), zone, MemberLanguage.KO)

    private fun at(dateTime: String): Instant = LocalDateTime.parse(dateTime).atZone(zone).toInstant()
}
