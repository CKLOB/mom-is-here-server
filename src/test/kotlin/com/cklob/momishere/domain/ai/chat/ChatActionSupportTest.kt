package com.cklob.momishere.domain.ai.chat

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatActionSupportTest {
    @Test
    fun `앱에 분명히 시킨 말만 시킨 말로 본다`() {
        listOf(
            "내일 3시에 치과 넣어줘",
            "장보기에서 두부 지워 주세요",
            "빨래 금요일로 미뤄",
            "우유 추가!",
            "엄마한테 물어봐",
            "가족한테 소식 올려",
            "send it to mom",
            "치과 취소해",
            "우유 샀다고 표시해",
            "Check off the milk",
            "Add milk to my list",
            "牛乳を追加して",
            "歯医者の予定を消してください",
        ).forEach { assertTrue(isClearOrder(it), it) }
    }

    @Test
    fun `일상 이야기와 물음은 시킨 말로 보지 않는다`() {
        listOf(
            "오늘 친구 만났어",
            "우유 샀어",
            "주말에 등산 갔다 왔어",
            "i bought a new bed and it squeaks",
            "발표 준비 다 완료했어",
            "예약 취소해도 돼?",
            "찌개에 두부 넣어 먹었어",
            "I added too much salt",
            "今日は友達に会った",
        ).forEach { assertFalse(isClearOrder(it), it) }
    }
}
