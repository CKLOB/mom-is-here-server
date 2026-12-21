package com.cklob.momishere.domain.knowhow

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class KnowledgeSearchTest {
    @Test
    fun `질문에서 두 글자 이상 단어를 중복 없이 소문자로 뽑는다`() {
        assertEquals(
            listOf("흰옷", "세탁", "얼룩은", "어떻게", "빼요", "pan"),
            extractKeywords("흰옷 세탁, 얼룩은 어떻게 빼요? 세탁 a PAN!"),
        )
    }

    @Test
    fun `단어가 많으면 앞에서부터 최대 개수만 쓴다`() {
        val question = (1..20).joinToString(" ") { "단어$it" }

        assertEquals(MAX_KEYWORDS, extractKeywords(question).size)
    }

    @Test
    fun `LIKE 패턴은 와일드카드 문자를 이스케이프하고 소문자로 감싼다`() {
        assertEquals("%100\\%\\_a\\\\b%", likePattern("100%_A\\b"))
    }

    @Test
    fun `제목 일치는 본문 일치보다 높게 치고 같은 점수는 입력 순서를 지킨다`() {
        val bodyOnly = doc(title = "빨래 기본", body = "얼룩 제거 방법")
        val titleHit = doc(title = "얼룩 제거", body = "기본")
        val both = doc(title = "흰옷 얼룩", body = "흰옷 세탁")
        val none = doc(title = "냉장고 정리", body = "칸 나누기")
        val bodyOnlyLater = doc(title = "세제", body = "얼룩")

        val ranked = rankByKeywordHits(listOf(none, bodyOnly, titleHit, bodyOnlyLater, both), listOf("얼룩", "흰옷"))

        assertEquals(listOf(both, titleHit, bodyOnly, bodyOnlyLater), ranked)
    }

    private fun doc(
        title: String,
        body: String,
    ) = KnowledgeDocument(
        category = KnowledgeCategory.LAUNDRY,
        title = title,
        body = body,
        sourceName = "출처",
        sourceUrl = "https://example.com",
        lastVerifiedAt = LocalDate.of(2026, 1, 1),
    )
}
