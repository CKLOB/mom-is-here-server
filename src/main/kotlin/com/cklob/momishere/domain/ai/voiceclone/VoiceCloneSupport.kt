package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.chat.FindAiAnswerReqDto
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import java.time.LocalDate
import java.time.Period

// 민법상 성년 나이. 성인 음성 제공자만 음색을 등록한다.
private const val ADULT_AGE = 19

// 한 번에 읽을 최대 글자 수. AI 답변 경로도 같은 상한을 둬 유료 합성 비용을 묶는다. OpenAI TTS 입력 한도(4096자)보다 작다.
const val MAX_SPEECH_CHARS = 2000

/** 합성 음성에 쓴 음색. 응답 헤더로 앱에 알린다. */
enum class VoiceSource {
    /** 제공자가 동의하고 등록한 음색 */
    CLONED,

    /** 기본 합성 음성 */
    DEFAULT,
}

fun isAdult(
    birthDate: LocalDate,
    today: LocalDate,
): Boolean = Period.between(birthDate, today).years >= ADULT_AGE

fun requireAdult(
    birthDate: LocalDate,
    today: LocalDate,
) {
    if (!isAdult(birthDate, today)) {
        throw ExpectedException("만 ${ADULT_AGE}세 이상 성인만 음색을 등록할 수 있습니다.", HttpStatus.FORBIDDEN)
    }
}

fun requireSelfVoiceConfirmed(selfVoiceConfirmed: Boolean) {
    if (!selfVoiceConfirmed) {
        throw ExpectedException("본인 목소리를 본인이 직접 녹음했는지 확인해 주세요.", HttpStatus.BAD_REQUEST)
    }
}

/**
 * 음색 제공자 본인이나 연결된 사람만 그 음색을 요청할 수 있다.
 * 음색이 없거나 제공자가 별도 동의를 철회했거나 이 자녀의 클론을 껐으면 기본 음성으로 전환한다.
 */
fun resolveVoiceSource(
    isSelfOrConnected: Boolean,
    hasClone: Boolean,
    ownerAgreed: Boolean,
): VoiceSource {
    if (!isSelfOrConnected) {
        throw ExpectedException("연결된 사람의 음색만 사용할 수 있습니다.", HttpStatus.FORBIDDEN)
    }
    return if (hasClone && ownerAgreed) VoiceSource.CLONED else VoiceSource.DEFAULT
}

/**
 * 읽을 문장을 정한다. text와 aiMessageId 중 하나만 받는다.
 * 사칭 방지: 등록한 음색(CLONED)은 요청자가 실제로 받은 AI 안내 답변만 읽는다. 자유 텍스트는 기본 음성만 읽는다.
 * 다른 사람이 받은 답변은 ChatService가 404로 막는다.
 */
fun resolveSpeechText(
    source: VoiceSource,
    requesterId: Long,
    text: String?,
    aiMessageId: Long?,
    chatService: ChatService,
): String {
    val freeText = text?.trim()?.takeIf { it.isNotEmpty() }
    if ((freeText == null) == (aiMessageId == null)) {
        throw ExpectedException("text와 aiMessageId 중 하나만 보내 주세요.", HttpStatus.BAD_REQUEST)
    }
    if (aiMessageId == null && source == VoiceSource.CLONED) {
        throw ExpectedException("등록한 음색은 받은 AI 안내 답변(aiMessageId)만 읽을 수 있습니다.", HttpStatus.FORBIDDEN)
    }
    val resolved =
        aiMessageId?.let { chatService.findAiAnswer(FindAiAnswerReqDto(memberId = requesterId, messageId = it)).trim() } ?: freeText!!
    if (resolved.length > MAX_SPEECH_CHARS) {
        throw ExpectedException("읽을 문장은 ${MAX_SPEECH_CHARS}자 이하여야 합니다.", HttpStatus.UNPROCESSABLE_ENTITY)
    }
    return resolved
}

/** 복제 음성 합성 하루(최근 24시간) 한도. 사칭 남용을 막는다. 요청자별·음색 소유자별로 따로 센다. */
@ConfigurationProperties("ai.voice-clone.rate-limit")
data class VoiceCloneRateLimitProperties(
    val perRequesterDaily: Int = 30,
    val perOwnerDaily: Int = 100,
)

/** 최근 24시간 복제 음성 합성 횟수가 한도에 닿았으면 429로 막는다. */
fun requireWithinCloneSynthesisLimit(
    requesterCount: Long,
    ownerCount: Long,
    limits: VoiceCloneRateLimitProperties,
) {
    if (requesterCount >= limits.perRequesterDaily || ownerCount >= limits.perOwnerDaily) {
        throw ExpectedException("등록한 음색으로 합성할 수 있는 하루 횟수를 넘었습니다. 잠시 뒤 다시 시도해 주세요.", HttpStatus.TOO_MANY_REQUESTS)
    }
}
