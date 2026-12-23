package com.cklob.momishere.domain.ai.action

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ActionSupportTest {
    private fun match(
        title: String,
        vararg names: String,
    ) = matchByTitle(title, names.toList()) { it }

    @Test
    fun `공백과 대소문자 차이는 같은 이름으로 본다`() {
        assertEquals(listOf("Dental Check"), match("dentalcheck", "Dental Check", "치과"))
        assertEquals(listOf("치과 예약"), match(" 치과예약 ", "치과 예약", "치과 예약 취소"))
    }

    @Test
    fun `자모가 풀린 글자도 같은 이름으로 본다`() {
        val decomposed = java.text.Normalizer.normalize("우유", java.text.Normalizer.Form.NFD)

        assertEquals(listOf(decomposed), match("우유", decomposed))
    }

    @Test
    fun `정확히 같은 것이 있으면 포함하는 것은 보지 않는다`() {
        assertEquals(listOf("우유"), match("우유", "우유식빵", "우유"))
    }

    @Test
    fun `같은 것이 없으면 말한 이름을 포함하는 것을 모두 준다`() {
        assertEquals(listOf("흰 우유", "우유식빵"), match("우유", "흰 우유", "우유식빵", "두부"))
        assertEquals(emptyList(), match("우유", "두부"))
    }

    @Test
    fun `말한 이름이 더 길면 짐작으로 고르지 않는다`() {
        assertEquals(emptyList(), match("치과 예약", "치과"))
        assertEquals(emptyList(), match("  ", "치과"))
    }

    @Test
    fun `없는 날짜와 시각은 INVALID다`() {
        listOf("2026-02-30", "내일", "2026/12/24").forEach {
            assertEquals(ActionStatus.INVALID, assertFailsWith<ActionStop> { ParsedCommand(ActionCommand("ADD_EVENT", date = it)) }.status)
        }
        listOf("25:00", "오후 3시").forEach {
            assertEquals(
                ActionStatus.INVALID,
                assertFailsWith<ActionStop> { ParsedCommand(ActionCommand("ADD_EVENT", newTime = it)) }.status,
            )
        }
    }

    @Test
    fun `빈 값은 없는 값으로 본다`() {
        val command = ParsedCommand(ActionCommand("ADD_EVENT", title = " ", date = "", newTitle = " 새 이름 "))

        assertEquals(null, command.title)
        assertEquals(null, command.date)
        assertEquals("새 이름", command.newTitle)
    }

    @Test
    fun `이름의 마지막 소리에 맞는 조사를 붙인다`() {
        mapOf("'두부'" to "를", "'수박'" to "을", "'건전지 3'" to "을", "'우유 2'" to "를", "'milk'" to "를", "'두부', '수박' 외 2개" to "를", "'🥛'" to "를")
            .forEach { (text, particle) -> assertEquals(particle, objectParticle(text), text) }
    }
}
