package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.clone.CloneProfileItem
import com.cklob.momishere.domain.ai.clone.ProfileCategory
import com.cklob.momishere.global.ai.client.models.CallContext
import com.cklob.momishere.global.ai.client.models.CallTicket
import com.cklob.momishere.global.ai.client.models.ParentProfile
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CallSessionTest {
    @Test
    fun `남성 호칭 페르소나는 아빠 음성, 나머지는 요청한 음성으로 말한다`() {
        listOf("아빠", "할아버지", "오빠", "형", "큰형", "외삼촌", "Dad", "Grandpa", "Grandfather", "お父さん", "おじいちゃん", "お兄さん").forEach {
            assertEquals(CallPersona.DAD, callPersonaFor(it, CallPersona.MOM), it)
        }
        listOf("엄마", "할머니", "언니", "이모", "형수", "Mom", "Grandma", "お母さん", "おばあちゃん").forEach {
            assertEquals(CallPersona.MOM, callPersonaFor(it, CallPersona.MOM), it)
        }
    }

    @Test
    fun `승인한 프로필을 카테고리별로 AI 서비스 프로필로 바꾸고 인용은 원문만 담는다`() {
        val items =
            listOf(
                CloneProfileItem(1, ProfileCategory.LIFESTYLE, "아침에 국을 끓인다", "국은 아침에 끓여야 해", 1),
                CloneProfileItem(2, ProfileCategory.EXPRESSION, "걱정을 먼저 말한다", "밥은 먹었니", 2),
            )

        val profile = requireNotNull(toParentProfile(CallPersona.DAD, items))

        assertEquals(ParentProfile.Label.아빠, profile.label)
        assertEquals(listOf("1"), profile.lifestyleTips?.map { it.id })
        assertEquals(listOf("국은 아침에 끓여야 해"), profile.lifestyleTips?.single()?.quotes)
        assertEquals(emptyList(), profile.advice)
        assertEquals("걱정을 먼저 말한다", profile.expressionTraits?.single()?.text)
    }

    @Test
    fun `승인한 항목이 없으면 프로필을 보내지 않아 기본 AI로 말한다`() {
        assertNull(toParentProfile(CallPersona.MOM, emptyList()))
    }

    @Test
    fun `페르소나와 말투를 AI 서비스 값으로 바꾼다`() {
        assertEquals(CallTicket.Persona.MOM, CallPersona.MOM.toTicketPersona())
        assertEquals(CallTicket.Persona.DAD, CallPersona.DAD.toTicketPersona())
        assertEquals(CallContext.Style.THOROUGH, AiStyle.METICULOUS.toCallStyle())
        assertEquals(
            AiStyle.entries.size,
            AiStyle.entries
                .map { it.toCallStyle() }
                .toSet()
                .size,
        )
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
