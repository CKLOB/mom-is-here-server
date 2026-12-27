package com.cklob.momishere.domain.ai.action

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** AI가 대신 거는 전화 설정 (#291, ADR 0035). [apiKey]는 환경 변수로만 넣는다. */
@ConfigurationProperties(prefix = "ai.phone-call")
data class PhoneCallProperties(
    val enabled: Boolean = false,
    val baseUrl: String = "https://api.koreaaitel.com/v1",
    val apiKey: String = "",
    val accountId: String = "",
    val agentId: String = "",
    /** 업체에서 받은 070 번호. */
    val fromNumber: String = "",
    /** 걸어도 되는 번호. 비어 있으면 아무 데도 걸지 않는다. */
    val allowedNumbers: Set<String> = emptySet(),
    /** 회원 한 명이 24시간 동안 거는 횟수. */
    val dailyLimit: Int = 3,
) {
    val usable: Boolean get() = enabled && listOf(apiKey, accountId, agentId, fromNumber).none { it.isBlank() }

    /** 로그에 남아도 키와 번호가 보이지 않게 한다. */
    override fun toString() = "PhoneCallProperties(enabled=$enabled)"

    fun allows(number: String): Boolean = allowedNumbers.any { toPhoneNumber(it) == number }
}

/** 끝까지 기다리는 시간. 업체의 AI는 5분에 끊는다. */
val PHONE_CALL_WINDOW: Duration = Duration.ofMinutes(15)

enum class PhoneCallOutcome(
    val text: String,
) {
    ANSWERED("통화했어요."),
    BUSY("통화 중이거나 받지 않겠다고 해서 전하지 못했어요."),
    NO_ANSWER("전화를 받지 않아서 전하지 못했어요."),
    NOT_CONNECTED("전화를 걸지 못했어요. 잠시 뒤 다시 말해 주세요."),
    UNKNOWN("전화가 어떻게 끝났는지 확인하지 못했어요."),
}

/** 거는 전화 하나. [number]는 전화가 끝나면 지운다. */
data class PhoneCall(
    val number: String?,
    val startedAt: Instant,
    /** 업체에 다시 요청해도 두 번 걸리지 않게 하는 값. */
    val requestKey: String = UUID.randomUUID().toString(),
    val callId: String? = null,
    val outcome: PhoneCallOutcome? = null,
    /** 상대가 한 말. */
    val said: String? = null,
) {
    override fun toString() = "PhoneCall(callId=$callId, outcome=$outcome)"
}

/** 휴대폰, 지역번호, 070만 받는다. 긴급번호, 대표번호, 유료 번호(060)와 국제전화는 null이다. */
fun toPhoneNumber(raw: String?): String? =
    raw
        ?.filterNot { it in " -()" }
        ?.replace(Regex("""^\+82"""), "0")
        ?.takeIf { Regex("""01[016789]\d{7,8}|02\d{7,8}|0(?:3[1-3]|4[1-4]|5[1-5]|6[1-4])\d{7,8}|070\d{8}""").matches(it) }
