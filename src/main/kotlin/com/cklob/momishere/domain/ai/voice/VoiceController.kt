package com.cklob.momishere.domain.ai.voice

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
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
                "음성 파일과 변환한 텍스트는 저장하지 않습니다.",
    )
    @PostMapping("/transcriptions", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun transcribe(
        @AuthenticationPrincipal memberId: Long,
        @RequestPart("audio") audio: MultipartFile,
    ): TranscriptResDto {
        validateAudioUpload(audio.size, audio.contentType)
        val file = AudioFile(audio.bytes, audio.originalFilename?.takeIf { it.isNotBlank() } ?: "audio", audio.contentType!!)
        return voiceService.transcribe(memberId, TranscribeVoiceReqDto(file))
    }

    @Operation(summary = "텍스트를 기본 합성 음성으로 변환", description = "텍스트를 기본 합성 음성으로 읽은 mp3를 돌려줍니다. 저장하지 않습니다.")
    // produces를 걸면 오류 응답(JSON)을 쓸 수 없어 성공 응답에만 형식을 붙인다.
    @PostMapping("/speech")
    fun synthesize(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: SynthesizeSpeechReqDto,
    ): ResponseEntity<ByteArray> =
        ResponseEntity
            .ok()
            .contentType(AUDIO_MPEG)
            .header(SYNTHETIC_VOICE_HEADER, "true")
            .body(voiceService.synthesize(memberId, reqDto))

    @Operation(
        summary = "통화에서 고를 수 있는 기본 목소리 목록",
        description =
            "AI 페르소나의 voiceKey로 고를 수 있는 기본 목소리와 미리 듣기 주소를 돌려줍니다. " +
                "relationLabel(예: 엄마, 할아버지)을 주면 그 관계에 어울리는 목소리만 돌려줍니다. " +
                "준비된 목소리가 없으면 빈 배열이고, 고르지 않으면 지금처럼 엄마·아빠 기본 음성으로 말합니다.",
    )
    @GetMapping("/defaults")
    fun listDefaultVoices(
        @RequestParam(required = false) relationLabel: String?,
    ): List<DefaultVoiceResDto> = voiceService.listDefaultVoices(relationLabel)
}

private val AUDIO_MPEG = MediaType.parseMediaType("audio/mpeg")

/** 합성 음성 응답에 붙여 실제 사람 목소리가 아님을 앱에 알린다. */
const val SYNTHETIC_VOICE_HEADER = "X-Synthetic-Voice"
