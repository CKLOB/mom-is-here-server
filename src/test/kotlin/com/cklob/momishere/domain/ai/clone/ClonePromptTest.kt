package com.cklob.momishere.domain.ai.clone

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClonePromptTest {
    private val objectMapper = jacksonObjectMapper()

    @Test
    fun `인터뷰 답변을 질문 번호와 함께 자료로 넣는다`() {
        val turn =
            buildProfileUserTurn(
                listOf(CloneInterviewAnswer(cloneId = 1, questionNo = 2, question = "자주 하는 잔소리는?", answer = "밥 먹었니")),
            )

        assertTrue(turn.contains("<answer questionNo=\"2\">"))
        assertTrue(turn.contains("자주 하는 잔소리는?"))
        assertTrue(turn.contains("밥 먹었니"))
    }

    @Test
    fun `프로필 초안을 읽고 알 수 없는 분류나 빈 값은 버린다`() {
        val json =
            objectMapper.readTree(
                """
                {"items":[
                  {"category":"ADVICE","summary":"뒤집어 빨기","quote":"뒤집어서 빨아라","questionNo":1},
                  {"category":"UNKNOWN","summary":"x","quote":"y","questionNo":1},
                  {"category":"LIFESTYLE","summary":"","quote":"y","questionNo":1}
                ]}
                """.trimIndent(),
            )

        assertEquals(
            listOf(DraftProfileItem(ProfileCategory.ADVICE, "뒤집어 빨기", "뒤집어서 빨아라", 1)),
            parseProfileDraft(json),
        )
    }

    @Test
    fun `프로필 생성 지시는 답변에 없는 말을 지어내지 말라고 한다`() {
        assertTrue(PROFILE_SYSTEM_PROMPT.contains("그대로"))
        assertTrue(PROFILE_SYSTEM_PROMPT.contains("지어내지"))
    }
}
