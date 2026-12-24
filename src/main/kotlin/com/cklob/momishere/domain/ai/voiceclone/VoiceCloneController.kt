package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.voice.AudioFile
import com.cklob.momishere.domain.ai.voice.SYNTHETIC_VOICE_HEADER
import com.cklob.momishere.domain.ai.voice.validateAudioUpload
import com.cklob.momishere.domain.auth.oauth.OAuthProvider
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.time.LocalDate

@Tag(name = "AI 음성 클로닝")
@RestController
@RequestMapping("/v1/ai-voice/clones")
class VoiceCloneController(
    private val voiceCloneService: VoiceCloneService,
) {
    @Operation(
        summary = "내 음색 등록",
        description =
            "VOICE_CLONE 별도 동의, 본인 확인, 만 19세 이상, 본인 목소리 확인을 모두 통과해야 등록합니다. " +
                "본인 확인은 가입한 공급자로 다시 로그인해 5분 안에 받은 ID 토큰(reauthProvider, reauthIdToken)으로 합니다. " +
                "음성 샘플(10MB 이하)과 생년월일은 저장하지 않습니다.",
    )
    @PostMapping("/me", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun register(
        @AuthenticationPrincipal memberId: Long,
        @RequestPart("sample") sample: MultipartFile,
        @RequestParam reauthProvider: OAuthProvider,
        @RequestParam reauthIdToken: String,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) birthDate: LocalDate,
        @RequestParam selfVoiceConfirmed: Boolean,
    ): VoiceCloneResDto {
        validateAudioUpload(sample.size, sample.contentType)
        val file = AudioFile(sample.bytes, sample.originalFilename?.takeIf { it.isNotBlank() } ?: "sample", sample.contentType!!)
        return voiceCloneService.register(
            RegisterVoiceCloneReqDto(memberId, file, reauthProvider, reauthIdToken, birthDate, selfVoiceConfirmed),
        )
    }

    @Operation(summary = "내 음색 조회", description = "등록한 음색이 있는지 돌려줍니다.")
    @GetMapping("/me")
    fun get(
        @AuthenticationPrincipal memberId: Long,
    ): VoiceCloneResDto = voiceCloneService.get(memberId)

    @Operation(summary = "내 음색 삭제", description = "등록한 음색을 공급자와 서버에서 지웁니다. VOICE_CLONE 동의를 철회해도 지워집니다.")
    @DeleteMapping("/me")
    fun delete(
        @AuthenticationPrincipal memberId: Long,
    ): ResponseEntity<Void> {
        voiceCloneService.delete(memberId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "연결된 사람의 음색으로 생활 안내 합성",
        description =
            "본인이나 연결된 사람의 음색으로 읽은 mp3를 돌려줍니다. text와 aiMessageId 중 하나만 보냅니다. " +
                "사칭 방지를 위해 등록한 음색은 요청자가 받은 AI 답변(aiMessageId)만 읽고, 자유 텍스트(text)로 요청하면 403입니다. " +
                "다른 사람이 받은 AI 답변은 404입니다. " +
                "등록한 음색 합성은 최근 24시간 동안 요청자별·음색 소유자별 한도(기본 30회·100회)가 있고, 넘으면 429입니다. " +
                "음색이 없거나 동의가 철회됐으면 기본 음성으로 읽으며, 기본 음성은 자유 텍스트도 읽습니다. " +
                "모든 응답은 합성 음성입니다: X-Synthetic-Voice: true 헤더를 항상 붙이고, X-Voice-Source(CLONED·DEFAULT)로 쓴 음색을 알립니다. " +
                "앱은 재생할 때 합성 음성임을 화면에 표시해야 합니다.",
    )
    @PostMapping("/{ownerId}/speech")
    fun synthesize(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable ownerId: Long,
        @Valid @RequestBody reqDto: ClonedSpeechReqDto,
    ): ResponseEntity<ByteArray> {
        val speech = voiceCloneService.synthesize(SynthesizeClonedSpeechReqDto(memberId, ownerId, reqDto.text, reqDto.aiMessageId))
        return speech.toResponse()
    }

    @Operation(
        summary = "연결된 사람의 음색을 쓸 수 있는지 조회",
        description =
            "본인이나 연결된 사람의 등록한 음색을 지금 쓸 수 있는지 돌려줍니다. 합성 횟수에 세지 않습니다. " +
                "앱은 등록한 음색으로 만든 음성을 저장했으면 이 값으로 지울지 정합니다.",
    )
    @GetMapping("/{ownerId}")
    fun findUsage(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable ownerId: Long,
    ): VoiceCloneUsageResDto = voiceCloneService.findUsage(memberId, ownerId)
}

/** 합성 음성임을 헤더로 표시한 mp3 응답. */
fun SynthesizedSpeechResDto.toResponse(): ResponseEntity<ByteArray> =
    ResponseEntity
        .ok()
        .contentType(MediaType.parseMediaType("audio/mpeg"))
        .header(SYNTHETIC_VOICE_HEADER, synthetic.toString())
        .header(VOICE_SOURCE_HEADER, source.name)
        .body(audio)

private const val VOICE_SOURCE_HEADER = "X-Voice-Source"
