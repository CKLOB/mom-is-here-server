package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.routine.CreateRoutineReqDto
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class StartAiCallBodyReqDto(
    @Schema(description = "통화할 AI입니다. MOM은 AI 엄마, DAD는 AI 아빠입니다.")
    @field:NotNull(message = "persona는 필수입니다.")
    val persona: CallPersona?,
)

data class StartAiCallReqDto(
    val memberId: Long,
    val persona: CallPersona,
)

data class AiCallStartResDto(
    val callId: Long,
    @Schema(description = "AI 통화 안내입니다. 통화 화면에 보여 줍니다. AI도 연결 직후 이 안내를 먼저 말합니다.")
    val notice: String,
    @Schema(description = "OpenAI Realtime API 임시 키입니다. 앱이 WebRTC로 연결할 때 Bearer 토큰으로 씁니다.")
    val clientSecret: String,
    @Schema(description = "임시 키 만료 시각입니다. 이 시각 전에 연결해야 합니다.")
    val clientSecretExpiresAt: Instant,
    @Schema(description = "앱이 SDP offer를 보낼 주소입니다.")
    val connectUrl: String,
    val model: String,
)

data class EndAiCallBodyReqDto(
    @Schema(description = "턴별 응답 지연(ms)입니다. 사용자 발화가 끝난 때부터 AI 첫 음성까지 앱이 잰 값입니다.")
    @field:Size(max = 1000, message = "latenciesMs는 1000개 이하여야 합니다.")
    val latenciesMs: List<Int> = emptyList(),
    @Schema(description = "사용자가 AI의 말을 끊은 횟수입니다.")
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
    @Schema(description = "통화 시작 API가 임시 키를 받기까지 걸린 시간(ms)입니다.")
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
