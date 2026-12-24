package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.voice.AudioFile
import com.cklob.momishere.domain.auth.oauth.OAuthProvider
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Size
import java.time.Instant
import java.time.LocalDate

data class RegisterVoiceCloneReqDto(
    val memberId: Long,
    val sample: AudioFile,
    /** 본인 확인으로 다시 로그인한 공급자와 그때 받은 ID 토큰 */
    val reauthProvider: OAuthProvider,
    val reauthIdToken: String,
    val birthDate: LocalDate,
    val selfVoiceConfirmed: Boolean,
)

data class ClonedSpeechReqDto(
    @Schema(description = "읽을 자유 텍스트입니다. 기본 음성으로만 읽습니다. aiMessageId와 함께 보낼 수 없습니다.")
    @field:Size(max = 1000, message = "text는 1000자 이하여야 합니다.")
    val text: String? = null,
    @Schema(description = "요청자가 받은 AI 답변 메시지 ID입니다. 등록한 음색은 이 답변만 읽습니다.")
    val aiMessageId: Long? = null,
)

data class SynthesizeClonedSpeechReqDto(
    val requesterId: Long,
    val ownerId: Long,
    val text: String?,
    val aiMessageId: Long?,
)

data class VoiceCloneResDto(
    @Schema(description = "등록한 음색이 있는지입니다.")
    val registered: Boolean,
    @Schema(description = "음색을 등록한 시각입니다. 없으면 null입니다.")
    val createdAt: Instant?,
)

data class VoiceCloneUsageResDto(
    @Schema(description = "등록한 음색을 지금 쓸 수 있는지입니다. 음색이 없거나 동의를 철회했거나 클론을 껐으면 false입니다.")
    val usable: Boolean,
    @Schema(description = "음색을 등록한 시각입니다. 지우고 다시 등록하면 바뀝니다. 쓸 수 없으면 null입니다.")
    val createdAt: Instant?,
)

/** 합성한 mp3와 사용한 음색. 컨트롤러가 헤더로 합성 음성임을 표시한다. */
class SynthesizedSpeechResDto(
    val audio: ByteArray,
    val source: VoiceSource,
    /** 항상 true. 실제 사람 목소리가 아닌 합성 음성이다. */
    val synthetic: Boolean = true,
)
