package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.knowhow.family.ApprovalStatus
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeIngredientDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeKind
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeResDto
import com.cklob.momishere.domain.shopping.PurchaseResDto
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LifeLookupSupportTest {
    // 수요일
    private val today = LocalDate.of(2026, 12, 23)

    @Test
    fun `질문에 나온 기간을 한국어와 영어와 일본어로 읽는다`() {
        val expected =
            mapOf(
                "다음 달 치과 언제야?" to ("2027-01-01" to "2027-01-31"),
                "다다음달 일정" to ("2027-02-01" to "2027-02-28"),
                "지난달에 뭐 했지" to ("2026-11-01" to "2026-11-30"),
                "다음 주 금요일에 뭐 있어?" to ("2026-12-28" to "2027-01-03"),
                "3주 뒤 일정" to ("2027-01-11" to "2027-01-17"),
                "10일 전에 뭐 샀지" to ("2026-12-13" to "2026-12-13"),
                "2개월 후에 뭐 있지" to ("2027-02-01" to "2027-02-28"),
                "1월 15일에 뭐 있어?" to ("2027-01-15" to "2027-01-15"),
                "9월에 병원 갔나?" to ("2026-09-01" to "2026-09-30"),
                "작년 3월에 여행 갔지?" to ("2025-03-01" to "2025-03-31"),
                "2025년 5월 2일" to ("2025-05-02" to "2025-05-02"),
                "28일에 약속 있어?" to ("2026-12-28" to "2026-12-28"),
                "15일에 약속 있어?" to ("2027-01-15" to "2027-01-15"),
                "어제 뭐 했지" to ("2026-12-22" to "2026-12-22"),
                "내년 일정" to ("2027-01-01" to "2027-12-31"),
                "What do I have next month?" to ("2027-01-01" to "2027-01-31"),
                "来月の予定は？" to ("2027-01-01" to "2027-01-31"),
                "先週何を買った？" to ("2026-12-14" to "2026-12-20"),
            )

        expected.forEach { (question, period) ->
            assertEquals(period, findPeriod(question, today)?.let { "${it.from}" to "${it.to}" }, question)
        }
    }

    @Test
    fun `기간이 없거나 없는 날짜면 null이다`() {
        listOf("흰옷에 묻은 김치 국물은 어떻게 빼요?", "이번 주문은 뭐였지", "13월 일정", "2월 30일 일정", "세제 3개월치").forEach {
            assertNull(findPeriod(it, today), it)
        }
    }

    @Test
    fun `기록을 묻지 않는 생활 질문에는 찾지 않는다`() {
        listOf("흰옷에 묻은 김치 국물은 어떻게 빼요?", "최근에 너무 힘들었어", "안녕", "세탁기 냄새 없애려면?").forEach {
            assertFalse(LifeQuestion(it, null, today).asksRecord, it)
        }
        listOf("치과 언제야?", "휴지 샀나?", "화장실 청소 마지막으로 한 게?", "다음 주 뭐 있어?", "when is my dentist appointment?").forEach {
            assertTrue(LifeQuestion(it, null, today).asksRecord, it)
        }
    }

    @Test
    fun `조사나 띄어쓰기가 달라도 이름을 찾고 가장 잘 맞는 것만 남긴다`() {
        fun match(
            question: String,
            vararg names: String,
        ) = matchByName(LifeQuestion(question, null, today).text, names.toList()) { it }

        assertEquals(listOf("치과검진", "치과 예약"), match("치과는 언제야?", "치과검진", "미용실 예약", "치과 예약"))
        assertEquals(listOf("세탁기청소"), match("세탁기 청소 언제 했지?", "욕실 청소", "세탁기청소"))
        assertEquals(listOf("두루마리 휴지"), match("휴지를 언제 샀지?", "두루마리 휴지", "물티슈"))
        assertEquals(listOf("쌀"), match("쌀은 언제 샀지?", "쌀", "보리쌀차", "파"))
        assertEquals(emptyList(), match("다음 일정 언제야?", "회사 일정", "다음 회의"))
        assertEquals(listOf("Dentist"), match("When is the dentist?", "Dentist", "Walk the dog"))
        assertEquals(listOf("歯医者の予約"), match("歯医者はいつ？", "歯医者の予約", "会議"))
    }

    @Test
    fun `앞 질문의 이름은 가리키는 말이 있을 때만 이어 쓴다`() {
        assertTrue("휴지" in LifeQuestion("그거 언제 샀지?", "휴지 얼마나 남았어?", today).text)
        assertFalse("치과" in LifeQuestion("휴지 언제 샀지?", "치과 언제야?", today).text)
    }

    @Test
    fun `일정은 기간 안의 것과 이름이 맞는 것을 고르고 상한을 지킨다`() {
        val events =
            listOf(event("치과", "2026-06-10"), event("치과", "2027-02-10"), event("부산 여행", "2026-12-31", "2027-01-02")) +
                List(40) { event("회의$it", "2027-01-20") }

        fun pick(question: String) = pickEvents(events, LifeQuestion(question, null, today), today)

        assertEquals(listOf("2026-06-10", "2027-02-10"), pick("치과 언제야?").map { it.startAt.toString().take(10) }.sorted())
        val nextMonth = pick("다음 달 치과 언제야?")
        assertTrue(nextMonth.any { it.title == "부산 여행" })
        assertTrue(nextMonth.any { it.title == "치과" && it.startAt.toString().startsWith("2027-02-10") })
        assertTrue(nextMonth.size <= 20)
        assertEquals("부산 여행", pick("다음 약속 언제야?").first().title)
        assertEquals(5, pick("다음 약속 언제야?").size)
        assertEquals(emptyList(), pick("휴지 언제 샀지?"))
    }

    @Test
    fun `구매 기록은 이름이 맞는 것과 물어본 기간에 산 것만 고른다`() {
        val purchases =
            listOf(purchase("휴지", "2026-12-03"), purchase("우유", "2026-11-20"), purchase("휴지", "2026-10-01")) +
                List(20) { purchase("휴지", "2026-08-${10 + it}") }

        fun pick(question: String) = pickPurchases(purchases, LifeQuestion(question, null, today))

        assertEquals(
            "2026-12-03",
            pick("휴지 언제 샀지?")
                .first()
                .purchasedAt
                .toString()
                .take(10),
        )
        assertEquals(10, pick("휴지 언제 샀지?").size)
        assertEquals(listOf("우유"), pick("지난달에 뭐 샀지?").map { it.name })
        assertEquals(emptyList(), pick("지난달 일정 뭐였지?"))
        assertEquals(emptyList(), pick("세제 언제 샀지?"))
    }

    @Test
    fun `레시피는 만드는 법을 물었고 요리 이름이 맞을 때만 고른다`() {
        val titles = listOf("할머니 김치찌개", "엄마 된장찌개", "김밥")

        fun pick(question: String) = pickRecipeTitles(titles, LifeQuestion(question, null, today))

        assertEquals(listOf("할머니 김치찌개"), pick("엄마 김치찌개 어떻게 끓였지?"))
        assertEquals(listOf("김밥"), pick("김밥 재료 뭐야?"))
        assertEquals(emptyList(), pick("김치찌개 먹었어"))
        assertEquals(emptyList(), pick("흰옷에 묻은 김치 국물은 어떻게 빼요?"))
        assertEquals(emptyList(), pick("엄마 잡채 어떻게 해?"))
    }

    @Test
    fun `긴 레시피는 줄이고 일부를 뺐다고 알린다`() {
        val short = recipe(steps = listOf("볶는다\n끓인다")).toLifeRecipe()
        assertEquals("조리 시간 30분 묵은지로", short?.content)
        assertEquals(listOf("묵은지 반 포기", "두부"), short?.ingredients)
        assertEquals(listOf("볶는다 끓인다"), short?.steps)
        assertEquals(false, short?.truncated)

        val long = recipe(steps = List(50) { "가".repeat(500) }).toLifeRecipe()
        assertEquals(15, long?.steps?.size)
        assertEquals(200, long?.steps?.first()?.length)
        assertEquals(true, long?.truncated)
    }

    private fun event(
        title: String,
        from: String,
        to: String = from,
    ) = CalendarEventResDto(
        id = 1L,
        title = title,
        startAt = Instant.parse("${from}T03:00:00Z"),
        endAt = Instant.parse("${to}T04:00:00Z"),
    )

    private fun purchase(
        name: String,
        on: String,
    ) = PurchaseResDto(name = name, purchasedAt = Instant.parse("${on}T03:00:00Z"))

    private fun recipe(steps: List<String>) =
        FamilyRecipeResDto(
            id = 1L,
            authorMemberId = 2L,
            kind = FamilyRecipeKind.RECIPE,
            title = "김치찌개",
            body = "묵은지로",
            ingredients = listOf(FamilyRecipeIngredientDto("묵은지", "반 포기"), FamilyRecipeIngredientDto("두부", null)),
            steps = steps,
            status = ApprovalStatus.APPROVED,
            reviewedByMemberId = 1L,
            createdAt = Instant.EPOCH,
            cookMinutes = 30,
        )
}
