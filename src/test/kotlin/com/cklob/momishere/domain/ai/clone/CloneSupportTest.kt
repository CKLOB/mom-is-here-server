package com.cklob.momishere.domain.ai.clone

import com.cklob.momishere.global.ai.client.models.ProfileDraft
import com.cklob.momishere.global.ai.client.models.ProfileItem
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CloneSupportTest {
    @Test
    fun `초대 동의 인터뷰 검토 활성 순서로 진행한다`() {
        var status = CloneStatus.INVITED
        status = nextStatus(status, CloneAction.CONSENT)
        status = nextStatus(status, CloneAction.ANSWER)
        status = nextStatus(status, CloneAction.GENERATE_PROFILE)
        status = nextStatus(status, CloneAction.APPROVE)

        assertEquals(CloneStatus.ACTIVE, status)
    }

    @Test
    fun `검토 중에 답변을 고치면 인터뷰로 돌아간다`() {
        assertEquals(CloneStatus.INTERVIEWING, nextStatus(CloneStatus.REVIEWING, CloneAction.ANSWER))
    }

    @Test
    fun `동의 전에는 인터뷰할 수 없고 검토 전에는 승인할 수 없다`() {
        val beforeConsent = assertFailsWith<ExpectedException> { nextStatus(CloneStatus.INVITED, CloneAction.ANSWER) }
        val beforeReview = assertFailsWith<ExpectedException> { nextStatus(CloneStatus.INTERVIEWING, CloneAction.APPROVE) }

        assertEquals(HttpStatus.CONFLICT, beforeConsent.status)
        assertEquals(HttpStatus.CONFLICT, beforeReview.status)
    }

    @Test
    fun `해제는 어느 단계에서나 할 수 있고 해제한 뒤에는 아무것도 할 수 없다`() {
        CloneStatus.entries.filter { it != CloneStatus.RELEASED }.forEach {
            assertEquals(CloneStatus.RELEASED, nextStatus(it, CloneAction.RELEASE))
        }
        CloneAction.entries.forEach {
            assertFailsWith<ExpectedException> { nextStatus(CloneStatus.RELEASED, it) }
        }
    }

    @Test
    fun `부모 답변에 그대로 있는 구절만 프로필 항목으로 남기고 번호를 매긴다`() {
        val answers = mapOf(1 to "빨래는 꼭 뒤집어서 빨아라. 그래야 보풀이 덜 생겨.", 2 to "밥은 거르지 마.")
        val drafts =
            listOf(
                draft(questionNo = 1, quote = "빨래는 꼭 뒤집어서 빨아라."),
                draft(questionNo = 1, quote = "세제는 많이 넣지 마라."),
                draft(questionNo = 3, quote = "밥은 거르지 마."),
                draft(questionNo = 2, quote = "  밥은 거르지 마.  "),
                draft(questionNo = 2, quote = " "),
            )

        val items = groundProfileItems(drafts, answers)

        assertEquals(listOf(1, 2), items.map { it.id })
        assertEquals(listOf("빨래는 꼭 뒤집어서 빨아라.", "밥은 거르지 마."), items.map { it.quote })
    }

    @Test
    fun `요약이 비어 있는 항목은 버린다`() {
        val items = groundProfileItems(listOf(draft(questionNo = 1, quote = "밥", summary = " ")), mapOf(1 to "밥"))

        assertTrue(items.isEmpty())
    }

    @Test
    fun `부모가 고른 항목만 승인한다`() {
        val draft = groundProfileItems(listOf(draft(1, "가"), draft(1, "나")), mapOf(1 to "가나"))

        assertEquals(listOf("나"), selectApprovedItems(draft, listOf(2)).map { it.quote })
    }

    @Test
    fun `고른 항목이 없거나 없는 번호면 400으로 막는다`() {
        val draft = groundProfileItems(listOf(draft(1, "가")), mapOf(1 to "가"))

        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { selectApprovedItems(draft, emptyList()) }.status)
        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { selectApprovedItems(draft, listOf(1, 9)) }.status)
    }

    @Test
    fun `인터뷰 질문 번호는 겹치지 않는다`() {
        assertEquals(INTERVIEW_QUESTIONS.size, INTERVIEW_QUESTIONS.map { it.no }.toSet().size)
    }

    private fun draft(
        questionNo: Int,
        quote: String,
        summary: String = "요약",
    ) = DraftProfileItem(category = ProfileCategory.ADVICE, summary = summary, quote = quote, questionNo = questionNo)

    @Test
    fun `프로필 초안은 부모 답변에 그대로 있는 첫 인용을 쓰고 그 답변 번호를 붙인다`() {
        val answers =
            listOf(
                CloneInterviewAnswer(cloneId = 1, questionNo = 1, question = "q1", answer = "빨래는 뒤집어서 빨아라"),
                CloneInterviewAnswer(cloneId = 1, questionNo = 5, question = "q5", answer = "밥은 챙겨 먹었니"),
            )
        val draft =
            ProfileDraft(
                lifestyleTips = listOf(ProfileItem("뒤집어 빨기", listOf("지어낸 말", "뒤집어서 빨아라"))),
                advice = listOf(ProfileItem("답변에 없음", listOf("지어낸 말"))),
                expressionTraits = listOf(ProfileItem("밥 챙김", listOf("밥은 챙겨 먹었니"))),
            )

        assertEquals(
            listOf(
                DraftProfileItem(ProfileCategory.LIFESTYLE, "뒤집어 빨기", "뒤집어서 빨아라", 1),
                DraftProfileItem(ProfileCategory.EXPRESSION, "밥 챙김", "밥은 챙겨 먹었니", 5),
            ),
            toDraftItems(draft, answers),
        )
    }

    @Test
    fun `인터뷰 답변을 질문과 함께 AI 서비스 요청으로 바꾼다`() {
        val turns = toInterviewTurns(listOf(CloneInterviewAnswer(cloneId = 1, questionNo = 2, question = "자주 하는 잔소리는?", answer = "밥 먹었니")))

        assertEquals("자주 하는 잔소리는?", turns.single().question)
        assertEquals("밥 먹었니", turns.single().answer)
    }

    @Test
    fun `합칠 때 다시 쓴 답변에 없는 옛 구절은 빼고 같은 구절은 새 항목으로 바꾼다`() {
        fun item(
            id: Int,
            quote: String,
            questionNo: Int,
        ) = CloneProfileItem(id, ProfileCategory.ADVICE, "요약", quote, questionNo)
        val approved = listOf(item(1, "이불은 매주", 1), item(2, "창문을 열어라", 1), item(3, "밥 먹어라", 2))
        val answers = mapOf(1 to "창문을 열어라. 이불은 격주로 빨아라", 2 to "밥 먹어라")

        val merged = mergeApprovedItems(approved, listOf(item(4, "창문을 열어라", 1), item(5, "격주로", 1)), answers)

        assertEquals(listOf(3, 4, 5), merged.map { it.id })
    }
}
