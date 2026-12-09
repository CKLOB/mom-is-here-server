package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CallSessionTest {
    @Test
    fun `통화 지시문은 시작 안내를 먼저 말하고 AI임을 밝히게 한다`() {
        val instructions = buildCallInstructions(CallPersona.MOM, "말투: 차분하게")

        assertTrue(instructions.contains(AI_CALL_NOTICE))
        assertTrue(instructions.contains("말투: 차분하게"))
        assertTrue(instructions.contains("엄마"))
        assertTrue(instructions.contains("AI"))
    }

    @Test
    fun `세션 설정은 발화 중단을 켜고 전사와 녹음 없이 작업 제안 도구만 연다`() {
        val request = buildClientSecretRequest(model = "realtime-model", voice = "marin", instructions = "지시문")

        @Suppress("UNCHECKED_CAST")
        val session = request["session"] as Map<String, Any?>
        assertEquals("realtime", session["type"])
        assertEquals("realtime-model", session["model"])
        assertEquals("지시문", session["instructions"])

        @Suppress("UNCHECKED_CAST")
        val audio = session["audio"] as Map<String, Map<String, Any?>>

        @Suppress("UNCHECKED_CAST")
        val turnDetection = audio.getValue("input")["turn_detection"] as Map<String, Any?>
        assertEquals(true, turnDetection["interrupt_response"])
        assertEquals(true, turnDetection["create_response"])
        assertFalse(audio.getValue("input").containsKey("transcription"))
        assertFalse(session.containsKey("tracing"))
        assertEquals("marin", audio.getValue("output")["voice"])

        @Suppress("UNCHECKED_CAST")
        val tools = session["tools"] as List<Map<String, Any?>>
        assertEquals(listOf(PROPOSE_TASK_TOOL), tools.map { it["name"] })
    }

    @Test
    fun `응답 지연 표본으로 평균, p95, 최댓값을 구한다`() {
        val summary = summarizeLatency((1..20).map { it * 100 })

        assertEquals(20, summary.count)
        assertEquals(1050, summary.avgMs)
        assertEquals(1900, summary.p95Ms)
        assertEquals(2000, summary.maxMs)
    }

    @Test
    fun `지연 표본이 없으면 값을 비워 둔다`() {
        val summary = summarizeLatency(emptyList())

        assertEquals(0, summary.count)
        assertNull(summary.avgMs)
        assertNull(summary.p95Ms)
        assertNull(summary.maxMs)
    }

    @Test
    fun `범위를 벗어난 지연 값은 400으로 거절한다`() {
        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { summarizeLatency(listOf(-1)) }.status)
        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { summarizeLatency(listOf(MAX_LATENCY_MS + 1)) }.status)
    }

    @Test
    fun `통화 종료는 한 번만 기록한다`() {
        val call = AiCall(memberId = 1L, persona = CallPersona.DAD, model = "m", setupLatencyMs = 300)
        val firstEnd = Instant.parse("2026-12-09T10:00:00Z")

        call.end(summarizeLatency(listOf(800, 1200)), bargeInCount = 2, endedAt = firstEnd)
        call.end(summarizeLatency(listOf(5000)), bargeInCount = 9, endedAt = firstEnd.plusSeconds(60))

        assertEquals(firstEnd, call.endedAt)
        assertEquals(2, call.turnCount)
        assertEquals(1000, call.avgLatencyMs)
        assertEquals(2, call.bargeInCount)
    }
}
