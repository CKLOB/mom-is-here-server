package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.voice.AudioFile
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.JsonNode
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import java.time.Duration

@ConfigurationProperties("ai.elevenlabs")
data class ElevenLabsProperties(
    val apiKey: String = "",
    val baseUrl: String = "https://api.elevenlabs.io",
    val ttsModel: String = "eleven_multilingual_v2",
    val timeout: Duration = Duration.ofSeconds(60),
)

@Configuration
@EnableConfigurationProperties(ElevenLabsProperties::class)
class ElevenLabsConfig {
    @Bean
    fun elevenLabsRestClient(
        builder: RestClient.Builder,
        properties: ElevenLabsProperties,
    ): RestClient =
        builder
            .baseUrl(properties.baseUrl)
            .defaultHeader("xi-api-key", properties.apiKey)
            .requestFactory(JdkClientHttpRequestFactory().apply { setReadTimeout(properties.timeout) })
            .build()
}

/** ElevenLabs 즉시 음성 클로닝 API로 음색을 만들고, 그 음색으로 합성하고, 지운다. 오류는 내부 내용을 숨긴 ExpectedException으로 바꾼다. */
@Component
class ElevenLabsVoiceCloneClient(
    private val elevenLabsRestClient: RestClient,
    private val properties: ElevenLabsProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 공급자 voice_id를 돌려준다. name에 개인정보를 넣지 않는다. */
    fun createVoice(
        name: String,
        sample: AudioFile,
    ): String {
        requireApiKey()
        val filePart =
            HttpEntity(
                object : ByteArrayResource(sample.bytes) {
                    override fun getFilename() = sample.filename
                },
                HttpHeaders().apply { contentType = MediaType.parseMediaType(sample.contentType) },
            )
        val body =
            LinkedMultiValueMap<String, Any>().apply {
                add("name", name)
                add("files", filePart)
            }
        val response =
            call {
                elevenLabsRestClient
                    .post()
                    .uri("/v1/voices/add")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(JsonNode::class.java)
            }
        return response?.path("voice_id")?.asText()?.takeIf { it.isNotBlank() } ?: throw failed()
    }

    /** 등록한 음색으로 읽은 mp3 바이트를 돌려준다. */
    fun synthesize(
        voiceId: String,
        text: String,
    ): ByteArray {
        requireApiKey()
        val body = mapOf("text" to text, "model_id" to properties.ttsModel)
        return call {
            elevenLabsRestClient
                .post()
                .uri("/v1/text-to-speech/{voiceId}?output_format=mp3_44100_128", voiceId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(ByteArray::class.java)
        }?.takeIf { it.isNotEmpty() } ?: throw failed()
    }

    /** 이미 없는 음색(404)은 지운 것으로 본다. */
    fun deleteVoice(voiceId: String) {
        requireApiKey()
        call {
            elevenLabsRestClient
                .delete()
                .uri("/v1/voices/{voiceId}", voiceId)
                .retrieve()
                .onStatus({ it.value() == 404 }) { _, _ -> log.info("ElevenLabs voice already deleted voiceId={}", voiceId) }
                .toBodilessEntity()
        }
    }

    private fun requireApiKey() {
        if (properties.apiKey.isBlank()) {
            log.warn("ELEVENLABS_API_KEY is not set")
            throw unavailable()
        }
    }

    // ponytail: 재시도 없이 한 번만 부른다. 429가 잦으면 retry-after를 따르는 재시도를 붙인다.
    private fun <T> call(request: () -> T): T =
        try {
            request()
        } catch (e: RestClientResponseException) {
            log.warn("ElevenLabs API error status={} body={}", e.statusCode.value(), e.responseBodyAsString.take(500))
            throw if (e.statusCode.value() in RETRYABLE_STATUS) unavailable() else failed()
        } catch (e: RestClientException) {
            log.warn("ElevenLabs API call failed", e)
            throw unavailable()
        }

    private fun unavailable() = ExpectedException("음색 처리가 잠시 지연되고 있습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.SERVICE_UNAVAILABLE)

    private fun failed() = ExpectedException("음색 처리에 실패했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)

    private companion object {
        // 429 요청 한도 초과, 500·503 일시 장애
        val RETRYABLE_STATUS = setOf(429, 500, 503)
    }
}
