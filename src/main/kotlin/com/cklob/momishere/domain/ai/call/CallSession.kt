package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Duration
import java.time.Instant
import kotlin.math.ceil

enum class CallPersona(
    val label: String,
) {
    MOM("엄마"),
    DAD("아빠"),
}

/** 통화를 시작할 때 화면에 보여 주고 AI가 먼저 읽는 안내. 실제 전화와 혼동되지 않게 한다. */
const val AI_CALL_NOTICE = "안녕, 엄빠 AI야. 지금은 실제 부모님이 아니라 AI와 통화하고 있어. 통화 내용은 녹음하지 않아."

/** 통화 중 AI가 작업 등록을 제안할 때 부르는 도구. 서버는 사용자가 앱에서 확인한 뒤에만 작업을 저장한다. */
const val PROPOSE_TASK_TOOL = "propose_task"

// 앱이 보고하는 턴 하나의 응답 지연(사용자 발화 끝 → AI 첫 음성) 상한이다. 이보다 크면 측정 오류로 본다.
const val MAX_LATENCY_MS = 60_000

// 앱이 임시 키를 받고 연결해야 하는 시간이다. 연결한 세션은 키가 만료돼도 이어진다.
val CLIENT_SECRET_TTL: Duration = Duration.ofSeconds(60)

/** 통화가 늦어도 끝났어야 하는 시각: 임시 키로 연결할 수 있는 마지막 순간에 최대 통화 시간을 더한다. */
fun latestCallEnd(
    startedAt: Instant,
    maxCallDuration: Duration,
): Instant = startedAt + CLIENT_SECRET_TTL + maxCallDuration

/** 이 시각보다 먼저 시작한 열린 통화는 이미 끝났어야 하므로 자동 종료 대상이다. */
fun staleCallCutoff(
    now: Instant,
    maxCallDuration: Duration,
): Instant = now - CLIENT_SECRET_TTL - maxCallDuration

fun buildCallInstructions(
    persona: CallPersona,
    styleInstruction: String,
): String =
    """
    너는 '엄빠' 앱의 AI 생활 도우미 'AI ${persona.label}'다. 사용자와 앱 안에서 전화처럼 음성으로 대화한다.

    지켜야 할 원칙:
    - 통화를 시작하면 다른 말보다 먼저 이 안내를 그대로 말한다: "$AI_CALL_NOTICE"
    - 너는 AI다. 사용자의 실제 ${persona.label}라고 말하거나, 실제 부모가 한 말이나 생각처럼 표현하지 않는다. 정체를 물으면 AI라고 밝힌다.
    - $styleInstruction
    - 한국어로, 전화 통화처럼 한두 문장씩 짧게 말한다. 사용자가 말을 끊으면 하던 말을 멈추고 사용자 말을 듣는다.
    - 요리, 세탁, 청소, 장보기, 일정 같은 생활 질문에 답한다. 확실하지 않은 내용은 확실하지 않다고 말한다.
    - 건강, 안전, 법률처럼 위험할 수 있는 문제는 일반 안내만 하고 전문가나 관련 기관에 확인하라고 권한다.
    - 사용자가 반복할 집안일을 등록하고 싶어 하면 $PROPOSE_TASK_TOOL 도구를 부른다. 도구를 불렀다고 등록된 것이 아니다. 앱 화면에서 확인해 달라고 말하고, 등록됐다는 결과를 받기 전에는 등록했다고 말하지 않는다.
    """.trimIndent()

private val PROPOSE_TASK_PARAMETERS =
    mapOf(
        "type" to "object",
        "properties" to
            mapOf(
                "name" to mapOf("type" to "string", "description" to "작업 이름. 50자 이하", "maxLength" to 50),
                "category" to mapOf("type" to "string", "enum" to RoutineCategory.entries.map { it.name }),
                "initialCycleDays" to mapOf("type" to "integer", "description" to "반복 주기(일)", "minimum" to 1),
            ),
        "required" to listOf("name", "category", "initialCycleDays"),
        "additionalProperties" to false,
    )

/**
 * Realtime API 임시 키 요청 본문. 앱은 이 키로 OpenAI에 WebRTC로 붙는다.
 * - 발화 중단(barge-in): semantic_vad가 사용자 발화를 감지하면 AI 응답을 끊는다(interrupt_response).
 * - 녹음 비활성: 입력 전사(transcription)와 트레이스(tracing)를 켜지 않는다.
 */
fun buildClientSecretRequest(
    model: String,
    voice: String,
    instructions: String,
): Map<String, Any?> =
    mapOf(
        // 앱이 키를 받고 곧바로 연결한다. 연결된 세션은 키가 만료돼도 이어진다.
        "expires_after" to mapOf("anchor" to "created_at", "seconds" to CLIENT_SECRET_TTL.seconds),
        "session" to
            mapOf(
                "type" to "realtime",
                "model" to model,
                "instructions" to instructions,
                "audio" to
                    mapOf(
                        "input" to
                            mapOf(
                                "turn_detection" to
                                    mapOf("type" to "semantic_vad", "create_response" to true, "interrupt_response" to true),
                            ),
                        "output" to mapOf("voice" to voice),
                    ),
                "tools" to
                    listOf(
                        mapOf(
                            "type" to "function",
                            "name" to PROPOSE_TASK_TOOL,
                            "description" to "사용자가 등록하고 싶어 하는 반복 집안일을 앱 화면에 확인 요청으로 띄운다. 저장은 사용자가 확인한 뒤에 된다.",
                            "parameters" to PROPOSE_TASK_PARAMETERS,
                        ),
                    ),
            ),
    )

data class LatencySummary(
    val count: Int,
    val avgMs: Int?,
    val p95Ms: Int?,
    val maxMs: Int?,
)

/** 턴별 응답 지연 표본을 요약한다. p95는 nearest-rank 방식이다. */
fun summarizeLatency(samplesMs: List<Int>): LatencySummary {
    if (samplesMs.any { it !in 0..MAX_LATENCY_MS }) {
        throw ExpectedException("응답 지연 값은 0 이상 ${MAX_LATENCY_MS}ms 이하여야 합니다.", HttpStatus.BAD_REQUEST)
    }
    if (samplesMs.isEmpty()) return LatencySummary(0, null, null, null)
    val sorted = samplesMs.sorted()
    return LatencySummary(
        count = sorted.size,
        avgMs = sorted.average().toInt(),
        p95Ms = sorted[ceil(sorted.size * 0.95).toInt() - 1],
        maxMs = sorted.last(),
    )
}
