package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.clone.CloneProfileItem
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.ai.clone.buildParentProfile
import com.cklob.momishere.global.ai.client.models.CallContext
import com.cklob.momishere.global.ai.client.models.CallTicket
import com.cklob.momishere.global.ai.client.models.ParentProfile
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

/** 통화 화면에 보여 주는 안내. AI 서비스도 연결 직후 고정 안내를 먼저 말한다. 실제 전화와 혼동되지 않게 한다. */
const val AI_CALL_NOTICE = "안녕, 엄빠 AI야. 지금은 실제 부모님이 아니라 AI와 통화하고 있어. 통화 내용은 녹음하지 않아."

/** 통화 요약 저장을 켰을 때의 안내. 요약을 남긴다는 말을 덧붙인다. */
const val AI_CALL_MEMO_NOTICE = "$AI_CALL_NOTICE 대신 통화 요약과 정한 일은 90일 동안 저장해."

/** 통화에서 말한 생활 사실을 기억하는 회원에게 덧붙이는 안내. */
const val AI_CALL_MEMORY_NOTICE = "네가 말한 음식과 집 이야기는 기억해 둘게."

// 앱이 보고하는 턴 하나의 응답 지연(AI 서비스 Latency 메시지 값)의 상한이다. 이보다 크면 측정 오류로 본다.
const val MAX_LATENCY_MS = 60_000

/** 통화가 늦어도 끝났어야 하는 시각: 티켓으로 연결할 수 있는 마지막 순간에 최대 통화 시간을 더한다. */
fun latestCallEnd(
    startedAt: Instant,
    ticketTtl: Duration,
    maxCallDuration: Duration,
): Instant = startedAt + ticketTtl + maxCallDuration

/** 이 시각보다 먼저 시작한 열린 통화는 이미 끝났어야 하므로 자동 종료 대상이다. */
fun staleCallCutoff(
    now: Instant,
    ticketTtl: Duration,
    maxCallDuration: Duration,
): Instant = now - ticketTtl - maxCallDuration

fun CallPersona.toTicketPersona(): CallTicket.Persona =
    when (this) {
        CallPersona.MOM -> CallTicket.Persona.MOM
        CallPersona.DAD -> CallTicket.Persona.DAD
    }

/** 관계 호칭을 여섯 갈래로 가른다. persona는 그 갈래가 엄마·아빠 어느 쪽 음성·프로필에 속하는지다. */
enum class RelationGroup(
    val persona: CallPersona,
) {
    MOM(CallPersona.MOM),
    DAD(CallPersona.DAD),
    OLDER_BROTHER(CallPersona.DAD),
    OLDER_SISTER(CallPersona.MOM),
    GRANDMA(CallPersona.MOM),
    GRANDPA(CallPersona.DAD),
}

// "할아버지"·"할머니"는 "아버"·"어머니" 계열 낱말을 품고 있어 아빠·엄마보다 먼저 봐야 한다
private val GRANDPA_RELATION =
    Regex("할아버|조부|\\bgrandpa\\b|\\bgrandfather\\b|\\bgranddad\\b|祖父|おじい", RegexOption.IGNORE_CASE)
private val GRANDMA_RELATION =
    Regex("할머|조모|\\bgrandma\\b|\\bgrandmother\\b|\\bgranny\\b|祖母|おばあ", RegexOption.IGNORE_CASE)

// "형부"(누나·언니의 남편)·"형수"(형·오빠의 아내)는 "형"을 품고 있지만 형·오빠가 아니다
private val OLDER_BROTHER_RELATION =
    Regex("형(?!부|수)|오빠|\\bbrother\\b|\\bbro\\b|兄|お兄", RegexOption.IGNORE_CASE)
private val OLDER_SISTER_RELATION =
    Regex("누나|언니|\\bsister\\b|姉|お姉", RegexOption.IGNORE_CASE)
private val MALE_RELATION =
    Regex("아빠|아버|삼촌|이모부|고모부|\\b(dad|father|papa|daddy)\\b|\\buncle\\b|父|おじ", RegexOption.IGNORE_CASE)

/**
 * 관계 호칭을 엄마·아빠·형오빠·누나언니·할머니·할아버지 여섯 갈래로 가른다. 조부모 호칭을 먼저 봐서
 * "할아버지"가 "아버" 때문에 아빠로, "할머니"가 엄마로 잘못 갈리지 않는다. 어디에도 안 맞으면
 * 요청한 페르소나 쪽(엄마나 아빠)으로 둔다 - 앱은 페르소나 통화에 늘 MOM을 보낸다.
 */
fun relationGroupFor(
    relationLabel: String,
    requested: CallPersona,
): RelationGroup {
    val label = relationLabel.trim()
    return when {
        GRANDPA_RELATION.containsMatchIn(label) -> RelationGroup.GRANDPA
        GRANDMA_RELATION.containsMatchIn(label) -> RelationGroup.GRANDMA
        OLDER_BROTHER_RELATION.containsMatchIn(label) -> RelationGroup.OLDER_BROTHER
        OLDER_SISTER_RELATION.containsMatchIn(label) -> RelationGroup.OLDER_SISTER
        MALE_RELATION.containsMatchIn(label) -> RelationGroup.DAD
        else -> if (requested == CallPersona.DAD) RelationGroup.DAD else RelationGroup.MOM
    }
}

/**
 * 사용자 지정 페르소나의 기본 음성을 관계 호칭으로 고른다. 앱은 페르소나 통화에 늘 MOM을 보내서 아빠나 할아버지도 엄마 음성으로 말했다.
 * 고를 수 있는 기본 목소리도 이 구분으로 나눈다. 페르소나에 고른 목소리가 있으면 통화는 그 목소리를 먼저 쓴다.
 * 형오빠·누나언니·할머니·할아버지까지 가르려면 [relationGroupFor]를 쓴다.
 */
fun callPersonaFor(
    relationLabel: String,
    requested: CallPersona,
): CallPersona = relationGroupFor(relationLabel, requested).persona

fun AiStyle.toCallStyle(): CallContext.Style =
    when (this) {
        AiStyle.GENTLE -> CallContext.Style.GENTLE
        AiStyle.METICULOUS -> CallContext.Style.THOROUGH
        AiStyle.CHEERFUL -> CallContext.Style.CHEERFUL
        AiStyle.PRACTICAL -> CallContext.Style.PRACTICAL
    }

/**
 * 부모가 승인한 프로필 항목을 AI 서비스 `ParentProfile`로 바꾼다. 항목이 없으면 null이라 기본 엄빠 AI로 말한다.
 * 항목 `quotes`에는 부모 답변 원문 인용만 담는다.
 */
fun toParentProfile(
    persona: CallPersona,
    items: List<CloneProfileItem>,
): ParentProfile? = buildParentProfile(if (persona == CallPersona.MOM) ParentLabel.MOM else ParentLabel.DAD, items)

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
