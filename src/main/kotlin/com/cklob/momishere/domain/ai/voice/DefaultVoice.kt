package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.domain.ai.call.CallPersona
import io.swagger.v3.oas.annotations.media.Schema
import org.springframework.boot.context.properties.ConfigurationProperties

private val VOICE_KEY = Regex("[a-z0-9-]{1,40}")

// AI 서비스 티켓의 voiceId 규칙과 같다. 어긋나면 AI 서비스가 티켓을 거절해 통화가 시작되지 않는다.
private val PROVIDER_VOICE_ID = Regex("[A-Za-z0-9]{1,64}")

/**
 * 통화에서 고를 수 있는 기본 목소리. 회원이 등록한 음색의 공급자 ID는 넣지 않는다. 넣으면 합성 음성 안내가 빠진다.
 * `persona`는 어느 관계에 보여 줄지 정한다. `previewUrl`은 비워 둘 수 있다.
 */
data class DefaultVoiceOption(
    val key: String,
    val persona: CallPersona,
    val name: String,
    val voiceId: String,
    val previewUrl: String? = null,
)

/** 비어 있으면 고를 목소리가 없고 AI 서비스의 엄마·아빠 기본 음성만 쓴다. */
@ConfigurationProperties("ai.voice")
data class DefaultVoiceProperties(
    val options: List<DefaultVoiceOption> = emptyList(),
) {
    init {
        options.forEach {
            require(VOICE_KEY.matches(it.key)) { "ai.voice.options key must match ${VOICE_KEY.pattern}: ${it.key}" }
            require(it.name.isNotBlank()) { "ai.voice.options name is blank: ${it.key}" }
            require(PROVIDER_VOICE_ID.matches(it.voiceId)) { "ai.voice.options voice-id is invalid: ${it.key}" }
            require(
                it.previewUrl.isNullOrBlank() || it.previewUrl.startsWith("https://"),
            ) { "ai.voice.options preview-url must be https: ${it.key}" }
        }
        require(options.distinctBy { it.key }.size == options.size) { "ai.voice.options has duplicate keys" }
    }

    fun find(key: String): DefaultVoiceOption? = options.firstOrNull { it.key == key }
}

data class DefaultVoiceResDto(
    @Schema(description = "목소리 키입니다. AI 페르소나의 voiceKey로 보냅니다.", example = "mom-warm")
    val key: String,
    @Schema(description = "어울리는 관계입니다. MOM은 엄마 쪽, DAD는 아빠 쪽입니다.")
    val persona: CallPersona,
    @Schema(description = "화면에 보여 줄 이름입니다.", example = "포근한 목소리")
    val name: String,
    @Schema(description = "미리 듣기 음성 파일 주소(https)입니다. 준비되지 않았으면 null입니다.")
    val previewUrl: String?,
)

fun DefaultVoiceOption.toResDto() =
    DefaultVoiceResDto(key = key, persona = persona, name = name, previewUrl = previewUrl?.takeIf { it.isNotBlank() })
