package com.cklob.momishere.domain.ai.voice

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant

data class TranscribeVoiceReqDto(
    val userId: Long,
    val audio: AudioFile,
)

data class SynthesizeSpeechReqDto(
    @Schema(description = "읽어 줄 텍스트입니다.")
    @field:NotBlank(message = "text는 비어 있을 수 없습니다.")
    @field:Size(max = 1000, message = "text는 1000자 이하여야 합니다.")
    val text: String,
)

data class QueryVoiceTranscriptsReqDto(
    val userId: Long,
)

data class DeleteVoiceTranscriptReqDto(
    val userId: Long,
    val transcriptId: Long,
)

data class DeleteAllVoiceTranscriptsReqDto(
    val userId: Long,
)

data class VoiceTranscriptResDto(
    val id: Long,
    @Schema(description = "음성을 텍스트로 바꾼 결과입니다.")
    val text: String,
    val createdAt: Instant,
)

fun VoiceTranscript.toResDto() =
    VoiceTranscriptResDto(
        id = requireNotNull(id),
        text = text,
        createdAt = createdAt,
    )
