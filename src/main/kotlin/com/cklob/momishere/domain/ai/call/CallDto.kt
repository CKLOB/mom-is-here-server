package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.voiceclone.VoiceSource
import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import com.cklob.momishere.global.ai.client.models.LifeLookup
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class StartAiCallBodyReqDto(
    @Schema(description = "통화할 AI입니다. MOM은 AI 엄마, DAD는 AI 아빠입니다. AI 서비스가 페르소나별 기본 음성과 말투로 말합니다.")
    @field:NotNull(message = "persona는 필수입니다.")
    val persona: CallPersona?,
    @Schema(description = "통화에 쓸 부모 클론 ID입니다. 없거나 활성 상태가 아니면 기본 AI로 말합니다.")
    val cloneId: Long? = null,
    @Schema(description = "등록한 음색을 쓸 회원 ID입니다. 본인이나 연결된 사람만 됩니다. 없거나 음색이 없으면 personaId의 페르소나에 고른 목소리나 기본 음성입니다.")
    val voiceOwnerId: Long? = null,
    @Schema(description = "통화에 쓸 사용자 지정 AI 페르소나 ID입니다. 본인 페르소나가 아니면 404입니다.")
    val personaId: Long? = null,
    @Schema(
        description =
            "수락할 안부 전화 요청 ID입니다. 지정하면 해당 요청을 ACCEPTED로 전환하고 생성된 통화와 연결합니다. " +
                "응답 대기(REQUESTED) 중이거나 MISSED가 된 지 5분(기본값) 안인 요청만 수락할 수 있고, 아니면 409입니다.",
    )
    val checkInCallId: Long? = null,
    @Schema(
        description =
            "이 폰에서 할 수 있고 사용자가 설정에서 켠 일입니다. ALARM, SMS, CALL, OPEN_APP, DELIVERY_CART를 씁니다. 모두 꺼져 있으면 빈 배열을 보냅니다. " +
                "보내지 않으면 폰이 실행하는 명령을 주지 않습니다.",
    )
    @field:Size(max = 20, message = "deviceCapabilities는 20개 이하여야 합니다.")
    val deviceCapabilities: List<String>? = null,
)

data class StartAiCallReqDto(
    val memberId: Long,
    val persona: CallPersona,
    val cloneId: Long? = null,
    val voiceOwnerId: Long? = null,
    val personaId: Long? = null,
    val checkInCallId: Long? = null,
    val deviceCapabilities: Set<DeviceCapability>? = null,
)

data class OngoingCallDto(
    val memberId: Long,
    val deviceCapabilities: Set<DeviceCapability>? = null,
)

data class AiCallStartResDto(
    val callId: Long,
    @Schema(description = "AI 통화 안내입니다. 통화 화면에 보여 줍니다. AI도 연결 직후 고정 안내를 먼저 말합니다.")
    val notice: String,
    @Schema(description = "AI 서비스 WebSocket 주소입니다. 앱이 이 주소에 Authorization: Bearer <ticket> 헤더로 연결합니다.")
    val connectUrl: String,
    @Schema(description = "통화 티켓(HS256 JWT)입니다. 1회용이고 expiresAt 전에 연결해야 합니다.")
    val ticket: String,
    @Schema(description = "티켓 만료 시각입니다.")
    val ticketExpiresAt: Instant,
    @Schema(description = "통화 맥락 JSON 문자열입니다. 앱은 파싱하지 말고 그대로 연결 후 첫 텍스트 메시지로 보냅니다. 티켓 ctxHash가 이 문자열의 SHA-256입니다.")
    val context: String,
    @Schema(description = "통화에 쓰는 음성입니다. CLONED면 부모가 등록한 음색이므로 화면에 합성 음성임을 표시합니다. DEFAULT는 기본 음성입니다.")
    val voiceSource: VoiceSource,
)

data class EndAiCallBodyReqDto(
    @Schema(description = "턴별 응답 지연(ms)입니다. AI 서비스가 턴마다 보낸 Latency 메시지 값을 모은 것입니다.")
    @field:Size(max = 1000, message = "latenciesMs는 1000개 이하여야 합니다.")
    val latenciesMs: List<Int> = emptyList(),
    @Schema(description = "사용자가 AI의 말을 끊은 횟수입니다. AI 서비스가 보낸 Interrupt 메시지 수입니다.")
    @field:Min(0, message = "bargeInCount는 0 이상이어야 합니다.")
    val bargeInCount: Int = 0,
)

data class EndAiCallReqDto(
    val memberId: Long,
    val callId: Long,
    val latenciesMs: List<Int>,
    val bargeInCount: Int,
)

data class AiCallResDto(
    val callId: Long,
    val persona: CallPersona,
    val startedAt: Instant,
    val endedAt: Instant?,
    @Schema(description = "통화 시작 API가 맥락과 티켓을 만드는 데 걸린 시간(ms)입니다.")
    val setupLatencyMs: Int,
    val turnCount: Int,
    val bargeInCount: Int,
    val avgLatencyMs: Int?,
    val p95LatencyMs: Int?,
    val maxLatencyMs: Int?,
)

fun AiCall.toResDto() =
    AiCallResDto(
        callId = requireNotNull(id),
        persona = persona,
        startedAt = startedAt,
        endedAt = endedAt,
        setupLatencyMs = setupLatencyMs,
        turnCount = turnCount,
        bargeInCount = bargeInCount,
        avgLatencyMs = avgLatencyMs,
        p95LatencyMs = p95LatencyMs,
        maxLatencyMs = maxLatencyMs,
    )

data class RegisterCallTaskReqDto(
    val memberId: Long,
    val callId: Long,
    val routine: CreateRoutineReqDto,
)

data class CallLookupReqDto(
    @Schema(description = "회원이 통화에서 방금 한 말입니다.")
    @field:NotBlank(message = "question은 필수입니다.")
    @field:Size(max = 1000, message = "question은 1000자 이하여야 합니다.")
    val question: String,
    @Schema(description = "회원이 바로 앞에 한 말입니다. '그거'가 가리키는 이름을 찾을 때 씁니다.")
    @field:Size(max = 1000, message = "previousQuestion은 1000자 이하여야 합니다.")
    val previousQuestion: String? = null,
)

data class CallLookupResDto(
    @Schema(description = "이번 말에 필요해 찾은 기록입니다. 찾을 것이 없으면 null입니다.")
    val lookup: LifeLookup?,
)

data class CallMemoResDto(
    val callId: Long,
    @Schema(description = "통화를 시작한 시각입니다. 채팅에 카드로 넣을 때 이 시각으로 자리를 정합니다.")
    val calledAt: Instant,
    val summary: String,
    @Schema(description = "통화에서 사용자가 정한 일입니다. 없으면 빈 배열입니다.")
    val decisions: List<String>,
)

fun AiCallMemo.toResDto() = CallMemoResDto(callId = callId, calledAt = createdAt, summary = summary.orEmpty(), decisions = decisions)
