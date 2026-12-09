package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.LocalDate
import java.time.Period

// 민법상 성년 나이. 성인 음성 제공자만 음색을 등록한다.
private const val ADULT_AGE = 19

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
 * 음색이 없거나 제공자가 별도 동의를 철회했으면 기본 음성으로 전환한다.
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
