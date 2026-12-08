package com.cklob.momishere.domain.ai.voice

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

@ConfigurationProperties("ai.openai")
data class OpenAiSpeechProperties(
    val apiKey: String = "",
    val baseUrl: String = "https://api.openai.com",
    val sttModel: String = "gpt-4o-mini-transcribe",
    val ttsModel: String = "gpt-4o-mini-tts",
    val voice: String = "coral",
    val timeout: Duration = Duration.ofSeconds(60),
)

@Configuration
@EnableConfigurationProperties(OpenAiSpeechProperties::class)
class OpenAiSpeechConfig {
    @Bean
    fun openAiSpeechRestClient(
        builder: RestClient.Builder,
        properties: OpenAiSpeechProperties,
    ): RestClient =
        builder
            .baseUrl(properties.baseUrl)
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer ${properties.apiKey}")
            .requestFactory(JdkClientHttpRequestFactory().apply { setReadTimeout(properties.timeout) })
            .build()
}

class AudioFile(
    val bytes: ByteArray,
    val filename: String,
    val contentType: String,
)

/** OpenAI 오디오 API로 한국어 STT·TTS를 한다. 오류는 내부 내용을 숨긴 ExpectedException으로 바꾼다. */
@Component
class OpenAiSpeechClient(
    private val openAiSpeechRestClient: RestClient,
    private val properties: OpenAiSpeechProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun transcribe(audio: AudioFile): String {
        requireApiKey()
        val filePart =
            HttpEntity(
                object : ByteArrayResource(audio.bytes) {
                    override fun getFilename() = audio.filename
                },
                HttpHeaders().apply { contentType = MediaType.parseMediaType(audio.contentType) },
            )
        val body =
            LinkedMultiValueMap<String, Any>().apply {
                add("file", filePart)
                add("model", properties.sttModel)
                add("language", "ko")
                add("response_format", "json")
            }
        val response =
            call {
                openAiSpeechRestClient
                    .post()
                    .uri("/v1/audio/transcriptions")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(JsonNode::class.java)
            }
        return response
            ?.path("text")
            ?.asText()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw ExpectedException("음성에서 말을 알아듣지 못했습니다. 다시 말해 주세요.", HttpStatus.UNPROCESSABLE_ENTITY)
    }

    /** 기본 합성 음성으로 읽은 mp3 바이트를 돌려준다. */
    fun synthesize(text: String): ByteArray {
        requireApiKey()
        val body =
            mapOf(
                "model" to properties.ttsModel,
                "voice" to properties.voice,
                "input" to text,
                "response_format" to "mp3",
            )
        return call {
            openAiSpeechRestClient
                .post()
                .uri("/v1/audio/speech")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(ByteArray::class.java)
        }?.takeIf { it.isNotEmpty() } ?: throw failed()
    }

    private fun requireApiKey() {
        if (properties.apiKey.isBlank()) {
            log.warn("OPENAI_API_KEY is not set")
            throw unavailable()
        }
    }

    // ponytail: 재시도 없이 한 번만 부른다. 429가 잦으면 retry-after를 따르는 재시도를 붙인다.
    private fun <T> call(request: () -> T): T =
        try {
            request()
        } catch (e: RestClientResponseException) {
            log.warn("OpenAI audio API error status={} body={}", e.statusCode.value(), e.responseBodyAsString.take(500))
            throw if (e.statusCode.value() in RETRYABLE_STATUS) unavailable() else failed()
        } catch (e: RestClientException) {
            log.warn("OpenAI audio API call failed", e)
            throw unavailable()
        }

    private fun unavailable() = ExpectedException("음성 변환이 잠시 지연되고 있습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.SERVICE_UNAVAILABLE)

    private fun failed() = ExpectedException("음성 변환에 실패했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)

    private companion object {
        // 429 요청 한도 초과, 500·503 일시 장애
        val RETRYABLE_STATUS = setOf(429, 500, 503)
    }
}
