package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.knowhow.KnowledgeCategory
import com.cklob.momishere.domain.knowhow.KnowledgeResDto
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.http.HttpStatus
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatPromptTest {
    private val objectMapper = jacksonObjectMapper()

    @Test
    fun `시스템 프롬프트는 AI임을 밝히고 실제 부모를 사칭하지 않도록 하며 기본 말투를 담는다`() {
        val system = buildSystemPrompt()

        assertTrue(system.contains("AI"))
        assertTrue(system.contains("실제 부모"))
        assertTrue(system.contains(DEFAULT_TONE))
    }

    @Test
    fun `근거 문서가 있으면 질문 앞에 번호와 출처를 붙여 넣는다`() {
        val turn = buildUserTurn("흰옷 얼룩 어떻게 빼요?", listOf(doc(id = 7, title = "흰옷 얼룩 제거")))

        assertTrue(turn.contains("<document id=\"7\">"))
        assertTrue(turn.contains("흰옷 얼룩 제거"))
        assertTrue(turn.contains("한국소비자원"))
        assertTrue(turn.trimEnd().endsWith("흰옷 얼룩 어떻게 빼요?"))
    }

    @Test
    fun `근거 문서가 없으면 일반 지식으로 답하라고 알린다`() {
        val turn = buildUserTurn("밥 짓는 법", emptyList())

        assertFalse(turn.contains("<document"))
        assertTrue(turn.contains("참고 문서가 없습니다"))
    }

    @Test
    fun `요청 본문에 모델과 대화 이력과 구조화 출력 스키마를 담는다`() {
        val history = listOf(LlmMessage("user", "이전 질문"), LlmMessage("assistant", "이전 답변"))

        val body = buildMessagesRequest("claude-sonnet-5-5", 16000, "시스템", history, "새 질문")

        assertEquals("claude-sonnet-5-5", body["model"])
        assertEquals(16000, body["max_tokens"])
        assertEquals("시스템", body["system"])
        assertEquals(
            listOf(
                mapOf("role" to "user", "content" to "이전 질문"),
                mapOf("role" to "assistant", "content" to "이전 답변"),
                mapOf("role" to "user", "content" to "새 질문"),
            ),
            body["messages"],
        )
        val format = objectMapper.valueToTree<com.fasterxml.jackson.databind.JsonNode>(body["output_config"])["format"]
        assertEquals("json_schema", format["type"].asText())
        assertEquals(
            listOf("answer", "usedSourceIds", "suggestedTasks"),
            format["schema"]["required"].map { it.asText() },
        )
    }

    @Test
    fun `대화 이력은 오래된 순으로 바꾸고 맨 앞의 AI 답변은 뺀다`() {
        val newestFirst =
            listOf(
                message(ChatRole.ASSISTANT, "답2"),
                message(ChatRole.USER, "질문2"),
                message(ChatRole.ASSISTANT, "답1"),
            )

        assertEquals(
            listOf(LlmMessage("user", "질문2"), LlmMessage("assistant", "답2")),
            toLlmHistory(newestFirst),
        )
    }

    @Test
    fun `응답의 텍스트 블록에서 답변과 근거 번호와 추천 작업을 읽는다`() {
        val response =
            response(
                stopReason = "end_turn",
                text = """{"answer":"찬물에 불리세요.","usedSourceIds":[7],"suggestedTasks":[{"title":"흰옷 애벌빨래"}]}""",
            )

        val answer = parseMessagesResponse(response, objectMapper)

        assertEquals(LlmAnswer("찬물에 불리세요.", listOf(7L), listOf(SuggestedTask("흰옷 애벌빨래"))), answer)
    }

    @Test
    fun `답변 거절은 422와 안전한 메시지로 바꾼다`() {
        val e = assertFailsWith<ExpectedException> { parseMessagesResponse(response("refusal", null), objectMapper) }

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.status)
    }

    @Test
    fun `잘린 응답이나 JSON이 아닌 응답은 502로 바꾼다`() {
        val truncated =
            assertFailsWith<ExpectedException> {
                parseMessagesResponse(response("max_tokens", """{"answer":"찬"""), objectMapper)
            }
        val broken =
            assertFailsWith<ExpectedException> {
                parseMessagesResponse(response("end_turn", "그냥 문장"), objectMapper)
            }

        assertEquals(HttpStatus.BAD_GATEWAY, truncated.status)
        assertEquals(HttpStatus.BAD_GATEWAY, broken.status)
    }

    @Test
    fun `모델이 쓴 근거 문서만 출처로 돌려주고 없는 번호는 무시한다`() {
        val documents = listOf(doc(id = 1, title = "A"), doc(id = 2, title = "B"))

        assertEquals(listOf("B"), citedSources(documents, listOf(2, 99)).map { it.title })
    }

    private fun response(
        stopReason: String,
        text: String?,
    ) = objectMapper.readTree(
        objectMapper.writeValueAsString(
            mapOf(
                "stop_reason" to stopReason,
                "content" to
                    listOfNotNull(
                        mapOf("type" to "thinking", "thinking" to ""),
                        text?.let { mapOf("type" to "text", "text" to it) },
                    ),
            ),
        ),
    )

    private fun message(
        role: ChatRole,
        content: String,
    ) = AiMessage(conversationId = 1, role = role, content = content)

    private fun doc(
        id: Long,
        title: String,
    ) = KnowledgeResDto(
        id = id,
        category = KnowledgeCategory.LAUNDRY,
        title = title,
        body = "본문",
        sourceName = "한국소비자원",
        sourceUrl = "https://example.com/$id",
        lastVerifiedAt = LocalDate.of(2026, 11, 1),
    )
}
