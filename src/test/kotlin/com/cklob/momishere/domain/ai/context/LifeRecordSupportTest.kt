package com.cklob.momishere.domain.ai.context

import com.cklob.momishere.domain.ai.context.RecordTopic.BILL
import com.cklob.momishere.domain.ai.context.RecordTopic.GUIDE
import com.cklob.momishere.domain.ai.context.RecordTopic.MY_TIP
import com.cklob.momishere.domain.ai.context.RecordTopic.RECEIVED_POST
import com.cklob.momishere.domain.ai.context.RecordTopic.RECEIVED_QUESTION
import com.cklob.momishere.domain.ai.context.RecordTopic.SAVED_TIP
import com.cklob.momishere.domain.ai.context.RecordTopic.SENT_POST
import com.cklob.momishere.domain.ai.context.RecordTopic.SENT_QUESTION
import com.cklob.momishere.domain.ai.context.RecordTopic.UNREAD_NOTIFICATION
import kotlin.test.Test
import kotlin.test.assertEquals

class LifeRecordSupportTest {
    @Test
    fun `물어본 기록의 종류만 고른다`() {
        val expected =
            mapOf(
                "내가 쓴 노하우 검토 끝났어?" to setOf(MY_TIP),
                "내 팁 뭐 있지" to setOf(MY_TIP),
                "저장한 노하우 보여줘" to setOf(SAVED_TIP),
                "Show me my saved tips" to setOf(SAVED_TIP),
                "이불 빨래 가이드 어디까지 했지?" to setOf(GUIDE),
                "이번 달 고정 지출 뭐 남았어?" to setOf(BILL),
                "공과금 언제 내야 해?" to setOf(BILL),
                "엄마한테 보낸 질문 답 왔어?" to setOf(SENT_QUESTION),
                "엄마가 된장찌개 뭐라고 했어?" to setOf(SENT_QUESTION),
                "답변 왔나?" to setOf(SENT_QUESTION),
                "나한테 온 질문 있어?" to setOf(RECEIVED_QUESTION),
                "아직 답 안 한 질문 있나?" to setOf(RECEIVED_QUESTION),
                "내가 올린 소식 뭐였지?" to setOf(SENT_POST),
                "엄마가 올린 소식 있어?" to setOf(RECEIVED_POST),
                "내가 받은 소식 보여줘" to setOf(RECEIVED_POST),
                "주고받은 소식 알려줘" to setOf(SENT_POST, RECEIVED_POST),
                "안 읽은 알림 몇 개야?" to setOf(UNREAD_NOTIFICATION),
                "알림 왔어?" to setOf(UNREAD_NOTIFICATION),
            )

        expected.forEach { (question, topics) ->
            assertEquals(topics, findRecordAsks(question).filterNot { it.nameOnly }.map { it.topic }.toSet(), question)
        }
    }

    @Test
    fun `생활 질문과 시키는 말에는 찾지 않는다`() {
        listOf(
            "빨래 잘하는 팁 알려줘",
            "음식 보관 노하우 좀",
            "엄마 질문 있어",
            "엄마 아까 뭐라고 했어?",
            "좋은 소식 있어!",
            "소식하는 법 알려줘",
            "알림 꺼줘",
            "이사 가이드 만들어줘",
            "공과금 아끼는 방법 알려줘",
            "안녕",
            "오늘 너무 힘들었어",
        ).forEach { assertEquals(emptyList(), findRecordAsks(it), it) }
    }

    @Test
    fun `이름으로만 물었으면 이름이 맞을 때만 쓰도록 표시한다`() {
        assertEquals(listOf(RecordAsk(BILL, nameOnly = true)), findRecordAsks("넷플릭스 얼마야?"))
        assertEquals(listOf(RecordAsk(GUIDE, nameOnly = true)), findRecordAsks("이사 가이드 알려줘"))
    }

    @Test
    fun `긴 글은 한 줄로 펴고 자른 표시를 남긴다`() {
        assertEquals("첫 줄 둘째 줄", clip("첫 줄\n둘째 줄", 10))
        assertEquals("🍲🍲…", clip("🍲🍲🍲", 2))
        assertEquals("", clip(" \n ", 10))
    }
}
