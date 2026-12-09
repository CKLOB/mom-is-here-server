package com.cklob.momishere.domain.consent

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConsentSupportTest {
    @Test
    fun `이력이 없으면 동의하지 않은 상태다`() {
        assertFalse(currentlyAgreed(null))
    }

    @Test
    fun `가장 최근 이력이 동의면 동의한 상태다`() {
        assertTrue(currentlyAgreed(consentLog(agreed = true)))
    }

    @Test
    fun `가장 최근 이력이 철회면 동의하지 않은 상태다`() {
        assertFalse(currentlyAgreed(consentLog(agreed = false)))
    }

    @Test
    fun `이력이 없으면 ResDto의 actedAt은 null이다`() {
        val resDto = toConsentResDto(ConsentType.VOICE, null)

        assertEquals(ConsentResDto(ConsentType.VOICE, agreed = false, actedAt = null), resDto)
    }

    @Test
    fun `동의하지 않았으면 FORBIDDEN 예외를 던진다`() {
        val exception = assertFailsWith<ExpectedException> { requireAgreedOrThrow(agreed = false, consentType = ConsentType.CLONE) }

        assertEquals(HttpStatus.FORBIDDEN, exception.status)
    }

    @Test
    fun `동의했으면 예외를 던지지 않는다`() {
        requireAgreedOrThrow(agreed = true, consentType = ConsentType.CLONE)
    }

    private fun consentLog(agreed: Boolean) =
        ConsentLog(
            memberId = 1L,
            consentType = ConsentType.FAMILY_CONNECT,
            agreed = agreed,
            actedAt = Instant.parse("2026-01-01T00:00:00Z"),
        )
}
