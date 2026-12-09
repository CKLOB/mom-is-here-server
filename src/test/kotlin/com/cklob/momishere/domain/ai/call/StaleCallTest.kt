package com.cklob.momishere.domain.ai.call

import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StaleCallTest {
    private val maxCallDuration = Duration.ofMinutes(60)
    private val startedAt = Instant.parse("2026-12-09T10:00:00Z")

    private fun call() = AiCall(memberId = 1L, persona = CallPersona.MOM, model = "m", setupLatencyMs = 100, startedAt = startedAt)

    @Test
    fun `통화는 임시 키 유효 시간과 최대 통화 시간이 지나면 끝난 것으로 본다`() {
        assertEquals(Instant.parse("2026-12-09T11:01:00Z"), latestCallEnd(startedAt, maxCallDuration))
    }

    @Test
    fun `최대 통화 시간이 지난 시작 시각만 정리 대상이다`() {
        val now = Instant.parse("2026-12-09T11:01:00Z")
        val cutoff = staleCallCutoff(now, maxCallDuration)

        assertEquals(startedAt, cutoff)
        assertTrue(startedAt.minusSeconds(1).isBefore(cutoff))
        assertFalse(startedAt.isBefore(cutoff))
    }

    @Test
    fun `자동 종료는 가능한 마지막 종료 시각을 채우고 자동 종료로 표시한다`() {
        val call = call()

        call.autoEnd(maxCallDuration)

        assertEquals(latestCallEnd(startedAt, maxCallDuration), call.endedAt)
        assertTrue(call.autoEnded)
        assertEquals(0, call.turnCount)
    }

    @Test
    fun `이미 끝난 통화는 자동 종료가 기록을 바꾸지 않는다`() {
        val call = call()
        val endedAt = startedAt.plusSeconds(300)
        call.end(summarizeLatency(listOf(500)), bargeInCount = 1, endedAt = endedAt)

        call.autoEnd(maxCallDuration)

        assertEquals(endedAt, call.endedAt)
        assertFalse(call.autoEnded)
    }
}
