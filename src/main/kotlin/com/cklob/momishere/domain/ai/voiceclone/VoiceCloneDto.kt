package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.voice.AudioFile
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant
import java.time.LocalDate

data class RegisterVoiceCloneReqDto(
    val memberId: Long,
    val sample: AudioFile,
    val password: String,
    val birthDate: LocalDate,
    val selfVoiceConfirmed: Boolean,
)

data class SynthesizeClonedSpeechReqDto(
    val requesterId: Long,
    val ownerId: Long,
    val text: String,
)

data class VoiceCloneResDto(
    @Schema(description = "등록한 음색이 있는지입니다.")
    val registered: Boolean,
    @Schema(description = "음색을 등록한 시각입니다. 없으면 null입니다.")
    val createdAt: Instant?,
)

/** 합성한 mp3와 사용한 음색. 컨트롤러가 헤더로 합성 음성임을 표시한다. */
class SynthesizedSpeechResDto(
    val audio: ByteArray,
    val source: VoiceSource,
)
