package com.cklob.momishere.domain.ai.voice

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class TranscribeVoiceReqDto(
    val audio: AudioFile,
)

data class SynthesizeSpeechReqDto(
    @Schema(description = "읽어 줄 텍스트입니다.")
    @field:NotBlank(message = "text는 비어 있을 수 없습니다.")
    @field:Size(max = 1000, message = "text는 1000자 이하여야 합니다.")
    val text: String,
)

data class TranscriptResDto(
    @Schema(description = "음성을 텍스트로 바꾼 결과입니다.")
    val text: String,
)
