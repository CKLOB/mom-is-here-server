package com.cklob.momishere.global.ai

import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.voiceclone.VoiceSource
import com.cklob.momishere.domain.ai.wakeup.CallWakeUpProposal
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.global.ai.client.models.CallContext
import com.cklob.momishere.global.ai.client.models.CallTicket
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.util.HexFormat
import java.util.UUID

/** 앱에 줄 통화 티켓과, 앱이 연결 직후 그대로 보낼 맥락 문자열. */
data class IssuedCallTicket(
    val ticket: String,
    val context: String,
    val expiresAt: Instant,
)

/** 티켓에 담을 음성. 출처가 CLONED면 AI 서비스가 시작 안내에서 합성 음성임을 밝힌다. 등록한 음색에 DEFAULT를 넣지 않는다. */
data class CallVoice(
    val voiceId: String,
    val source: VoiceSource,
)

/**
 * AI 서비스 `/v1/calls` WebSocket 통화 티켓을 발급한다 (ai ADR 0002 §2, ai docs/api/calls-websocket.md).
 *
 * HS256 JWT이고 클레임은 생성 모델 `CallTicket`이다. `ctxHash`는 `context` 문자열 UTF-8 바이트의 SHA-256이라,
 * 앱은 `context`를 다시 직렬화하지 않고 그대로 첫 메시지로 보내야 한다. `persona`는 통화 페르소나이고, `voice`는 동의받은 복제 음색이나 고른 기본 목소리가 있을 때만 넣는다. 1회용(jti) 검사는 AI 서비스가 한다.
 * CALL_TICKET_SECRET이 비어 있으면 503이다.
 */
@Component
class CallTicketIssuer(
    private val properties: AiServiceProperties,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private val key =
        properties.callTicketSecret.takeIf { it.isNotBlank() }?.let {
            // AI 서비스는 비밀의 UTF-8 바이트로 검증한다. HS256 키는 32바이트 이상이어야 한다.
            check(it.toByteArray().size >= MIN_SECRET_BYTES) { "CALL_TICKET_SECRET must be at least $MIN_SECRET_BYTES bytes" }
            Keys.hmacShaKeyFor(it.toByteArray())
        }

    fun issue(
        userId: Long,
        callSessionId: String,
        context: CallContext,
        persona: CallTicket.Persona?,
        voice: CallVoice?,
        language: MemberLanguage = MemberLanguage.KO,
        checkIn: Boolean = false,
        keepMemo: Boolean = false,
        remember: Boolean = false,
        canAct: Boolean = false,
        canLookup: Boolean = false,
        canSearch: Boolean = false,
        deviceCapabilities: Set<DeviceCapability>? = null,
        wakeUpProposal: CallWakeUpProposal? = null,
    ): IssuedCallTicket {
        val signingKey =
            key ?: run {
                log.warn("CALL_TICKET_SECRET is not set")
                throw ExpectedException("통화를 잠시 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.SERVICE_UNAVAILABLE)
            }
        // aiObjectMapper는 null 필드를 뺀다. AI의 CallContext.history는 null을 받지 않는다.
        val contextNode = aiObjectMapper.valueToTree<ObjectNode>(context)
        contextNode.set<ArrayNode>("history", aiObjectMapper.valueToTree(context.history ?: emptyList<ChatTurn>()))
        val contextJson = aiObjectMapper.writeValueAsString(contextNode)
        val expiresAt = clock.instant().plus(properties.callTicketTtl)
        val claims =
            CallTicket(
                sub = userId.toString(),
                sid = callSessionId,
                jti = UUID.randomUUID().toString(),
                exp = BigDecimal.valueOf(expiresAt.epochSecond),
                ctxHash = sha256Hex(contextJson),
                persona = persona,
                voiceId = voice?.voiceId,
            )
        val claimsNode = withLanguage(claims, language)
        // 복제 음색과 기본 목소리를 구분한다. AI 서비스는 값이 없으면 복제 음색으로 본다.
        if (voice != null) claimsNode.put("voiceSource", voice.source.name.lowercase())
        // 안부 전화일 때만 넣는 선택 클레임이다. AI 서비스는 모르는 클레임을 무시한다.
        if (checkIn) claimsNode.put("checkIn", true)
        // 요약을 남길 통화일 때만 넣는다. AI 서비스가 통화가 끝난 뒤 요약을 잠시 들고 있는다.
        if (keepMemo) claimsNode.put("keepMemo", true)
        // 기억에 동의한 회원의 통화일 때만 넣는다. AI 서비스가 생활 사실도 요약과 함께 들고 있는다.
        if (remember) claimsNode.put("remember", true)
        // 통화에서 말로 시킨 일을 할 수 있을 때만 넣는다. AI 서비스가 통화 중에 server의 /internal/ai-calls를 부른다 (ADR 0027).
        if (canAct) claimsNode.put("canAct", true)
        // 폰 명령을 아는 앱의 통화일 때만 넣는다. 비어 있으면 앱 설정에서 모두 끈 것이다 (ADR 0029).
        if (deviceCapabilities != null) {
            claimsNode.set<ArrayNode>("deviceCapabilities", aiObjectMapper.valueToTree(deviceCapabilities))
        }
        // 아직 답을 듣지 못한 깨워주기 제안이 있을 때만 넣는다. AI 서비스가 통화에서 한 번 꺼낸다 (ADR 0030).
        if (wakeUpProposal != null) claimsNode.set<ObjectNode>("wakeUpProposal", aiObjectMapper.valueToTree(wakeUpProposal))
        // 통화에서 앱의 기록을 물을 수 있을 때만 넣는다. AI 서비스가 통화 중에 server의 /internal/ai-calls/{sid}/lookup을 부른다 (ADR 0028).
        if (canLookup) claimsNode.put("canLookup", true)
        // 통화에서 웹을 찾아 답해도 될 때만 넣는다 (ADR 0033).
        if (canSearch) claimsNode.put("canSearch", true)
        val ticket =
            Jwts
                .builder()
                .content(aiObjectMapper.writeValueAsBytes(claimsNode))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact()
        return IssuedCallTicket(ticket = ticket, context = contextJson, expiresAt = expiresAt)
    }

    private fun sha256Hex(text: String): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

    private companion object {
        const val MIN_SECRET_BYTES = 32
    }
}
