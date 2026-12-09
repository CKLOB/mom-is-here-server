package com.cklob.momishere.domain.ai.clone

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
}
