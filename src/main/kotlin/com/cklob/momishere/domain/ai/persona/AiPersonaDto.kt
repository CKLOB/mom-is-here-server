package com.cklob.momishere.domain.ai.persona

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.voice.DefaultVoiceProperties
import com.cklob.momishere.global.ai.client.models.CustomPersona
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

data class CreateAiPersonaBodyReqDto(
    @Schema(description = "페르소나 이름입니다. 최대 20자.", example = "우리 엄마")
    @field:NotBlank(message = "이름은 필수입니다.")
    @field:Size(max = MAX_PERSONA_NAME_LENGTH, message = "이름은 20자 이하여야 합니다.")
    val name: String,
    @Schema(description = "관계 호칭입니다. 최대 10자.", example = "엄마")
    @field:NotBlank(message = "관계 호칭은 필수입니다.")
    @field:Size(max = MAX_PERSONA_RELATION_LABEL_LENGTH, message = "관계 호칭은 10자 이하여야 합니다.")
    val relationLabel: String,
    @Schema(description = "말버릇·성격·자주 하는 말 등 특징입니다. 최대 500자, 선택.", example = "다정하지만 밥 챙겨 먹으라고 자주 잔소리한다.")
    @field:Size(max = MAX_PERSONA_TRAITS_LENGTH, message = "특징은 500자 이하여야 합니다.")
    val traits: String? = null,
    @Schema(description = "기본 말투 프리셋입니다. 선택이며, 설정하면 채팅·통화 시 이 말투를 우선 사용합니다.")
    val tonePreset: AiStyle? = null,
    @Schema(description = "통화에 쓸 기본 목소리 키입니다. GET /v1/ai-voice/defaults의 key입니다. 생략하면 기본 음성이고, 목록에 없으면 400입니다.")
    val voiceKey: String? = null,
) {
    fun toServiceReqDto(memberId: Long) =
        CreateAiPersonaReqDto(
            memberId = memberId,
            name = name,
            relationLabel = relationLabel,
            traits = traits,
            tonePreset = tonePreset,
            voiceKey = voiceKey,
        )
}

data class UpdateAiPersonaBodyReqDto(
    @Schema(description = "변경할 이름입니다. 생략하면 유지합니다. 최대 20자.")
    @field:Size(max = MAX_PERSONA_NAME_LENGTH, message = "이름은 20자 이하여야 합니다.")
    val name: String? = null,
    @Schema(description = "변경할 관계 호칭입니다. 생략하면 유지합니다. 최대 10자.")
    @field:Size(max = MAX_PERSONA_RELATION_LABEL_LENGTH, message = "관계 호칭은 10자 이하여야 합니다.")
    val relationLabel: String? = null,
    @Schema(description = "변경할 특징입니다. 생략하면 유지하고, 빈 문자열(\"\")을 보내면 지웁니다. 최대 500자.")
    @field:Size(max = MAX_PERSONA_TRAITS_LENGTH, message = "특징은 500자 이하여야 합니다.")
    val traits: String? = null,
    @Schema(
        description = "변경할 말투 프리셋입니다. 생략하면 유지하고, null을 보내면 지웁니다.",
        implementation = AiStyle::class,
        nullable = true,
    )
    val tonePreset: Optional<AiStyle>? = null,
    @Schema(
        description =
            "변경할 목소리 키입니다. 생략하면 유지하고, 빈 문자열(\"\")을 보내면 기본 음성으로 되돌립니다. 목록에 없으면 400입니다. " +
                "관계를 엄마 쪽에서 아빠 쪽으로(또는 반대로) 바꾸면서 생략하면 어울리지 않는 목소리는 기본 음성으로 돌아갑니다.",
    )
    val voiceKey: String? = null,
) {
    fun toServiceReqDto(
        memberId: Long,
        personaId: Long,
    ) = UpdateAiPersonaReqDto(
        memberId = memberId,
        personaId = personaId,
        name = name,
        relationLabel = relationLabel,
        traits = traits,
        tonePreset = tonePreset?.getOrNull(),
        clearTonePreset = tonePreset?.isPresent == false,
        voiceKey = voiceKey,
    )
}

data class CreateAiPersonaReqDto(
    val memberId: Long,
    val name: String,
    val relationLabel: String,
    val traits: String? = null,
    val tonePreset: AiStyle? = null,
    val voiceKey: String? = null,
)

data class UpdateAiPersonaReqDto(
    val memberId: Long,
    val personaId: Long,
    val name: String? = null,
    val relationLabel: String? = null,
    val traits: String? = null,
    val tonePreset: AiStyle? = null,
    val clearTonePreset: Boolean = false,
    val voiceKey: String? = null,
)

data class AiPersonaIdReqDto(
    val memberId: Long,
    val personaId: Long,
)

data class UploadAiPersonaPhotoReqDto(
    val memberId: Long,
    val personaId: Long,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UploadAiPersonaPhotoReqDto) return false
        return memberId == other.memberId && personaId == other.personaId && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = memberId.hashCode()
        result = 31 * result + personaId.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

data class AiPersonaResDto(
    val id: Long,
    val name: String,
    val relationLabel: String,
    val traits: String?,
    val tonePreset: AiStyle?,
    val hasPhoto: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    @Schema(description = "고른 목소리 키입니다. 고르지 않았거나 더는 제공하지 않는 목소리면 null이고 기본 음성으로 통화합니다.")
    val voiceKey: String? = null,
)

data class AiPersonaPhotoContent(
    val bytes: ByteArray,
    val contentType: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AiPersonaPhotoContent) return false
        return bytes.contentEquals(other.bytes) && contentType == other.contentType
    }

    override fun hashCode(): Int = 31 * bytes.contentHashCode() + contentType.hashCode()
}

/** 채팅·통화에서 AI 서비스로 넘길 페르소나 정보. */
data class AiPersonaPromptData(
    val name: String,
    val relationLabel: String,
    val traits: String?,
    val tonePreset: AiStyle?,
    val voiceKey: String? = null,
) {
    fun toCustomPersona(): CustomPersona =
        CustomPersona(
            name = name,
            relationLabel = relationLabel,
            traits = traits,
        )
}

fun AiPersona.toResDto(voices: DefaultVoiceProperties) =
    AiPersonaResDto(
        id = requireNotNull(id),
        name = name,
        relationLabel = relationLabel,
        traits = traits,
        tonePreset = tonePreset,
        voiceKey = voiceKey?.takeIf { voices.find(it) != null },
        hasPhoto = hasPhoto,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
