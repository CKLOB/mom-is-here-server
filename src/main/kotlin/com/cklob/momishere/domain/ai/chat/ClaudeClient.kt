package com.cklob.momishere.domain.ai.chat

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicRetryableException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.GatewayTimeoutException
import com.anthropic.errors.OverloadedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.ServiceUnavailableException
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaMessage
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.time.Duration

@ConfigurationProperties("ai.anthropic")
data class AnthropicProperties(
    val apiKey: String = "",
    val model: String = "claude-opus-5-5",
    val maxTokens: Long = 16000,
    val timeout: Duration = Duration.ofSeconds(120),
)

@Configuration
@EnableConfigurationProperties(AnthropicProperties::class)
class AnthropicConfig

/** Anthropic 메시지 API를 공식 Java SDK로 스트리밍 없이 호출한다. SDK가 일시 오류를 기본 2번 재시도한다. */
@Component
class ClaudeClient(
    private val properties: AnthropicProperties,
    private val objectMapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 키가 없어도 앱은 떠야 하므로 처음 호출할 때 만든다.
    private val client: AnthropicClient by lazy {
        AnthropicOkHttpClient
            .builder()
            .apiKey(properties.apiKey)
            .timeout(properties.timeout)
            .build()
    }

    fun ask(
        system: String,
        messages: List<LlmMessage>,
    ): LlmAnswer = parseAnswer(askJson(system, messages, ANSWER_SCHEMA))

    /** 주어진 스키마로 구조화 출력을 받아 JSON으로 돌려준다. */
    fun askJson(
        system: String,
        messages: List<LlmMessage>,
        schema: BetaJsonOutputFormat.Schema,
    ): JsonNode {
        if (properties.apiKey.isBlank()) {
            log.warn("ANTHROPIC_API_KEY is not set")
            throw unavailable()
        }
        val params =
            buildMessagesRequest(properties.model, properties.maxTokens, system, messages.dropLast(1), messages.last().content, schema)
        val message =
            try {
                client.beta().messages().create(params)
            } catch (e: AnthropicException) {
                log.warn("Anthropic API call failed", e)
                throw toExpectedException(e)
            }
        return readMessageJson(message, objectMapper)
    }
}

fun readMessageJson(
    message: BetaMessage,
    objectMapper: ObjectMapper,
): JsonNode {
    val text = message.content().firstNotNullOfOrNull { it.text().orElse(null) }?.text()
    return readStructuredJson(message.stopReason().orElse(null)?.asString(), text, objectMapper)
}

fun parseMessage(
    message: BetaMessage,
    objectMapper: ObjectMapper,
): LlmAnswer = parseAnswer(readMessageJson(message, objectMapper))

/** SDK 예외를 내부 내용을 숨긴 ExpectedException으로 바꾼다. 하위 클래스부터 검사한다. */
fun toExpectedException(e: AnthropicException): ExpectedException =
    when (e) {
        // 429 요청 한도 초과, 529 과부하, 503 일시 장애, 504 시간 초과. SDK 재시도 뒤에도 실패한 경우다.
        is RateLimitException, is OverloadedException, is ServiceUnavailableException, is GatewayTimeoutException -> unavailable()
        is AnthropicServiceException -> failed()
        // 연결 실패나 응답 대기 시간 초과
        is AnthropicIoException, is AnthropicRetryableException -> unavailable()
        else -> failed()
    }

private fun unavailable() = ExpectedException("AI 답변이 잠시 지연되고 있습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.SERVICE_UNAVAILABLE)

private fun failed() = ExpectedException("AI 답변을 받지 못했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)
