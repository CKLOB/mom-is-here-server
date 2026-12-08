package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import java.time.Duration

@ConfigurationProperties("ai.anthropic")
data class AnthropicProperties(
    val apiKey: String = "",
    val model: String = "claude-sonnet-5-5",
    val baseUrl: String = "https://api.anthropic.com",
    val maxTokens: Int = 16000,
    val timeout: Duration = Duration.ofSeconds(120),
)

@Configuration
@EnableConfigurationProperties(AnthropicProperties::class)
class AnthropicConfig {
    @Bean
    fun anthropicRestClient(
        builder: RestClient.Builder,
        properties: AnthropicProperties,
    ): RestClient =
        builder
            .baseUrl(properties.baseUrl)
            .defaultHeader("x-api-key", properties.apiKey)
            .defaultHeader("anthropic-version", "2026-10-21")
            // 요청 본문의 fallbacks와 짝이다. fallbacks를 지원하지 않는 모델로 바꾸면 둘 다 뺀다.
            .defaultHeader("anthropic-beta", "server-side-fallback-2026-07-01")
            .requestFactory(JdkClientHttpRequestFactory().apply { setReadTimeout(properties.timeout) })
            .build()
}

/** Anthropic 메시지 API를 스트리밍 없이 호출한다. 오류는 내부 내용을 숨긴 ExpectedException으로 바꾼다. */
@Component
class AnthropicClient(
    private val anthropicRestClient: RestClient,
    private val properties: AnthropicProperties,
    private val objectMapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun ask(
        system: String,
        messages: List<LlmMessage>,
    ): LlmAnswer {
        if (properties.apiKey.isBlank()) {
            log.warn("ANTHROPIC_API_KEY is not set")
            throw unavailable()
        }
        val body =
            buildMessagesRequest(properties.model, properties.maxTokens, system, messages.dropLast(1), messages.last().content)
        // ponytail: 재시도 없이 한 번만 부른다. 429·529가 잦으면 retry-after를 따르는 재시도를 붙인다.
        val response =
            try {
                anthropicRestClient
                    .post()
                    .uri("/v1/messages")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode::class.java)
            } catch (e: RestClientResponseException) {
                log.warn("Anthropic API error status={} body={}", e.statusCode.value(), e.responseBodyAsString.take(500))
                throw if (e.statusCode.value() in RETRYABLE_STATUS) unavailable() else failed()
            } catch (e: RestClientException) {
                log.warn("Anthropic API call failed", e)
                throw unavailable()
            }
        return parseMessagesResponse(response ?: throw failed(), objectMapper)
    }

    private fun unavailable() = ExpectedException("AI 답변이 잠시 지연되고 있습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.SERVICE_UNAVAILABLE)

    private fun failed() = ExpectedException("AI 답변을 받지 못했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)

    private companion object {
        // 429 요청 한도 초과, 529 과부하, 503 일시 장애
        val RETRYABLE_STATUS = setOf(429, 503, 529)
    }
}
