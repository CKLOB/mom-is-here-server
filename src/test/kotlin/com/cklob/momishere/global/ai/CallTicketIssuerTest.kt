package com.cklob.momishere.global.ai

import com.cklob.momishere.domain.ai.voiceclone.VoiceSource
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.global.ai.client.models.CallContext
import com.cklob.momishere.global.ai.client.models.CallTicket
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import org.springframework.http.HttpStatus
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class CallTicketIssuerTest {
    private val secret = "call-ticket-secret-for-tests-32bytes!!"
    private val now = Instant.parse("2026-12-14T00:00:00Z")
    private val objectMapper = jacksonObjectMapper()
    private val issuer =
        CallTicketIssuer(
            AiServiceProperties(callTicketSecret = secret),
            Clock.fixed(now, ZoneOffset.UTC),
        )
    private val context = CallContext(style = CallContext.Style.GENTLE, familyId = "family-1")

    // ai app/calls/ticket.py verify와 같은 방식으로 검사한다: HS256 헤더, 비밀 UTF-8 바이트의 HMAC, 클레임 JSON.
    private fun decode(ticket: String): Pair<Map<String, Any?>, Map<String, Any?>> {
        val (head, payload, sig) = ticket.split(".")
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
        assertContentEquals(mac.doFinal("$head.$payload".toByteArray()), Base64.getUrlDecoder().decode(sig))
        val decoder = Base64.getUrlDecoder()
        return objectMapper.readValue<Map<String, Any?>>(decoder.decode(head)) to
            objectMapper.readValue<Map<String, Any?>>(decoder.decode(payload))
    }

    @Test
    fun `AI 서비스가 검증하는 클레임으로 HS256 서명한다`() {
        val issued =
            issuer.issue(
                userId = 7L,
                callSessionId = "call-1",
                context = context,
                persona = CallTicket.Persona.MOM,
                voice = CallVoice("voice123", VoiceSource.CLONED),
            )

        val (header, claims) = decode(issued.ticket)
        assertEquals("HS256", header["alg"])
        assertEquals("7", claims["sub"])
        assertEquals("call-1", claims["sid"])
        assertEquals("voice123", claims["voiceId"])
        assertEquals("cloned", claims["voiceSource"])
        assertEquals("mom", claims["persona"])
        assertEquals("ko", claims["language"])
        assertEquals(now.plusSeconds(60).epochSecond, (claims["exp"] as Number).toLong())
        assertEquals(now.plusSeconds(60), issued.expiresAt)
        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(issued.context.toByteArray()))
        assertEquals(hash, claims["ctxHash"])
        // 생성된 CallContext는 기본 빈 이력을 포함한다. AI는 history: null을 거부한다.
        val serializedContext = objectMapper.readValue<Map<String, Any?>>(issued.context)
        assertEquals("gentle", serializedContext["style"])
        assertEquals(emptyList<Any>(), serializedContext["history"])
        assertEquals("family-1", serializedContext["familyId"])
    }

    @Test
    fun `null 통화 이력은 빈 배열로 보낸다`() {
        val issued = issuer.issue(7L, "call-1", context.copy(history = null), null, null)
        val serializedContext = objectMapper.readValue<Map<String, Any?>>(issued.context)

        assertEquals(emptyList<Any>(), serializedContext["history"])
        val claims = decode(issued.ticket).second
        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(issued.context.toByteArray()))
        assertEquals(hash, claims["ctxHash"])
    }

    @Test
    fun `티켓마다 jti가 다르다`() {
        val first = decode(issuer.issue(7L, "call-1", context, null, null).ticket).second
        val second = decode(issuer.issue(7L, "call-1", context, null, null).ticket).second

        assertNotEquals(first["jti"], second["jti"])
        assertEquals(false, first.containsKey("voiceId"))
        assertEquals(false, first.containsKey("voiceSource"))
        assertEquals(false, first.containsKey("persona"))
    }

    @Test
    fun `고른 기본 음성은 등록한 음색과 구분해 담는다`() {
        val claims = decode(issuer.issue(7L, "call-1", context, null, CallVoice("voice123", VoiceSource.DEFAULT)).ticket).second

        assertEquals("voice123", claims["voiceId"])
        assertEquals("default", claims["voiceSource"])
    }

    @Test
    fun `말로 바꾸기를 쓸 수 있는 통화만 canAct 클레임을 넣는다`() {
        val acting = decode(issuer.issue(7L, "call-1", context, null, null, canAct = true).ticket).second
        val normal = decode(issuer.issue(7L, "call-1", context, null, null).ticket).second

        assertEquals(true, acting["canAct"])
        assertEquals(false, normal.containsKey("canAct"))
    }

    @Test
    fun `안부 전화만 checkIn 클레임을 넣는다`() {
        val checkIn = decode(issuer.issue(7L, "call-1", context, null, null, checkIn = true).ticket).second
        val normal = decode(issuer.issue(7L, "call-1", context, null, null).ticket).second

        assertEquals(true, checkIn["checkIn"])
        assertEquals(false, normal.containsKey("checkIn"))
    }

    @Test
    fun `서명 키가 비어 있으면 503이다`() {
        val unconfigured = CallTicketIssuer(AiServiceProperties())

        val e = assertFailsWith<ExpectedException> { unconfigured.issue(7L, "call-1", context, null, null) }
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
    }

    @Test
    fun `서명 키가 32바이트보다 짧으면 시작하지 않는다`() {
        assertFailsWith<IllegalStateException> { CallTicketIssuer(AiServiceProperties(callTicketSecret = "short")) }
    }

    @Test
    fun `회원 언어를 소문자 language 클레임으로 넣는다`() {
        val issued =
            issuer.issue(
                userId = 7L,
                callSessionId = "call-ja",
                context = context,
                persona = CallTicket.Persona.DAD,
                voice = null,
                language = MemberLanguage.JA,
            )

        val (_, claims) = decode(issued.ticket)
        assertEquals("ja", claims["language"])
    }
}
