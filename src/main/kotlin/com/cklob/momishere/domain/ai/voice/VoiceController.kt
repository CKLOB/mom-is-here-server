package com.cklob.momishere.domain.ai.voice

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@Tag(name = "AI 음성")
@RestController
@RequestMapping("/v1/ai-voice")
class VoiceController(
    private val voiceService: VoiceService,
) {
    @Operation(
        summary = "음성 질문을 텍스트로 변환",
        description =
            "짧은 음성 파일(10MB 이하, mp3·m4a·wav·webm·ogg·flac)을 받아 한국어 텍스트를 돌려줍니다. " +
                "음성 파일은 저장하지 않고, 변환한 텍스트만 음성 기록으로 남깁니다.",
    )
    @PostMapping("/transcriptions", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun transcribe(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @RequestPart("audio") audio: MultipartFile,
    ): VoiceTranscriptResDto {
        validateAudioUpload(audio.size, audio.contentType)
        val file = AudioFile(audio.bytes, audio.originalFilename?.takeIf { it.isNotBlank() } ?: "audio", audio.contentType!!)
        return voiceService.transcribe(TranscribeVoiceReqDto(userId, file))
    }

    @Operation(summary = "텍스트를 기본 합성 음성으로 변환", description = "텍스트를 기본 합성 음성으로 읽은 mp3를 돌려줍니다.")
    // produces를 걸면 오류 응답(JSON)을 쓸 수 없어 성공 응답에만 형식을 붙인다.
    @PostMapping("/speech")
    fun synthesize(
        @Valid @RequestBody reqDto: SynthesizeSpeechReqDto,
    ): ResponseEntity<ByteArray> = ResponseEntity.ok().contentType(AUDIO_MPEG).body(voiceService.synthesize(reqDto))

    @Operation(summary = "음성 기록 조회", description = "음성 질문을 변환한 텍스트를 최근 순으로 최대 100건 돌려줍니다.")
    @GetMapping("/transcriptions")
    fun queryTranscripts(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
    ): List<VoiceTranscriptResDto> = voiceService.queryTranscripts(QueryVoiceTranscriptsReqDto(userId))

    @Operation(summary = "음성 기록 한 건 삭제")
    @DeleteMapping("/transcriptions/{transcriptId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteTranscript(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @PathVariable transcriptId: Long,
    ) = voiceService.deleteTranscript(DeleteVoiceTranscriptReqDto(userId, transcriptId))

    @Operation(summary = "음성 기록 전체 삭제")
    @DeleteMapping("/transcriptions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteAllTranscripts(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
    ) = voiceService.deleteAllTranscripts(DeleteAllVoiceTranscriptsReqDto(userId))
}

private val AUDIO_MPEG = MediaType.parseMediaType("audio/mpeg")
