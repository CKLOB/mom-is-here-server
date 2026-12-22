package com.cklob.momishere.global.ai

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.global.ai.client.infrastructure.Serializer
import com.cklob.momishere.global.ai.client.models.Problem
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.node.ObjectNode
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.convert.DurationUnit
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import java.net.SocketTimeoutException
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.time.temporal.ChronoUnit
import java.util.UUID

/** AI 서비스(mom-is-here-ai) 연결 설정 (ai ADR 0002 §2). 값은 환경 변수로만 넣는다. */
@ConfigurationProperties("ai.service")
data class AiServiceProperties(
    val baseUrl: String = "",
    val serviceToken: String = "",
    val connectTimeout: Duration = Duration.ofSeconds(2),
    // LLM 응답을 기다리는 시간이다. AI 서비스가 제공자 타임아웃(504)을 먼저 돌려줄 수 있게 넉넉히 둔다.
    val readTimeout: Duration = Duration.ofSeconds(60),
    // 통화 티켓 서명 키. 서비스 토큰과 다른 값이어야 한다.
    val callTicketSecret: String = "",
    val callTicketTtl: Duration = Duration.ofSeconds(60),
    // 앱이 통화 티켓으로 붙을 AI 서비스 WebSocket 주소 (wss://<AI 서비스>/v1/calls). 비어 있으면 통화 시작이 503이다.
    val callWsUrl: String = "",
    // AI 서비스 CALL_MAX_SECONDS와 같은 값. AI는 이 시간에 닿으면 통화를 닫는다.
    @DurationUnit(ChronoUnit.SECONDS) val callMaxDuration: Duration = Duration.ofSeconds(1800),
)

@Configuration
@EnableConfigurationProperties(AiServiceProperties::class)
class AiServiceConfig

/**
 * AI 서비스를 생성 클라이언트(`global.ai.client.apis`)로 부른다.
 *
 * 사용: `aiServiceClient.call(memberId) { NagsApi(it).createNagV1NagsPost(request) }`.
 * 서비스 토큰·`X-User-Id`·`X-Request-Id`를 붙이고, Problem Details의 `code`·`retryable`로 ExpectedException을 만든다.
 * AI_BASE_URL이나 AI_SERVICE_TOKEN이 비어 있으면 503이다.
 */
@Component
class AiServiceClient(
    builder: RestClient.Builder,
    properties: AiServiceProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private val httpClient = HttpClient.newBuilder().connectTimeout(properties.connectTimeout).build()

    private val restClient: RestClient? =
        if (properties.baseUrl.isBlank() || properties.serviceToken.isBlank()) {
            null
        } else {
            builder
                .baseUrl(properties.baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer ${properties.serviceToken}")
                .requestFactory(JdkClientHttpRequestFactory(httpClient).apply { setReadTimeout(properties.readTimeout) })
                // 생성 Serializer로 주고받는다: null 필드를 빼고(AI는 null을 받지 않는 기본값 필드가 있다) 모르는 필드는 무시한다(ai ADR 0002 §7).
                .messageConverters { converters ->
                    converters.removeIf { it is MappingJackson2HttpMessageConverter }
                    converters.add(MappingJackson2HttpMessageConverter(Serializer.jacksonObjectMapper))
                }.build()
        }

    // ponytail: 재시도 없이 한 번만 부른다. retryable 오류가 잦으면 여기서 짧은 재시도를 붙인다.
    // readTimeout을 주면 이 호출만 그 시간으로 기다린다. 정해진 시각에 도는 스케줄러·브리핑처럼 오래 막히면 안 되는 호출이 쓴다.
    // userId가 null이면 X-User-Id를 보내지 않는다. 탈퇴한 회원의 데이터를 지울 때 쓴다.
    fun <T> call(
        userId: Long?,
        readTimeout: Duration? = null,
        request: (RestClient) -> T,
    ): T {
        val base =
            restClient ?: run {
                log.warn("AI_BASE_URL or AI_SERVICE_TOKEN is not set")
                throw unavailable()
            }
        val requestId = UUID.randomUUID().toString()
        val clientBuilder =
            base
                .mutate()
                .defaultHeader(REQUEST_ID_HEADER, requestId)
        if (userId != null) clientBuilder.defaultHeader(USER_ID_HEADER, userId.toString())
        if (readTimeout != null) {
            clientBuilder.requestFactory(JdkClientHttpRequestFactory(httpClient).apply { setReadTimeout(readTimeout) })
        }
        val client = clientBuilder.build()
        return try {
            request(client)
        } catch (e: RestClientResponseException) {
            throw fromProblem(e, requestId)
        } catch (e: ResourceAccessException) {
            log.warn("AI service call failed requestId={}", requestId, e)
            // 연결 타임아웃은 AI 서비스가 내려간 것으로 보고 503, 응답 대기 타임아웃은 504다.
            val cause = e.cause
            throw if (cause !is HttpConnectTimeoutException &&
                (cause is SocketTimeoutException || cause is HttpTimeoutException)
            ) {
                timeout()
            } else {
                unavailable()
            }
        } catch (e: RestClientException) {
            // 응답 본문을 모델로 읽지 못한 경우 등. 계약이 어긋난 것이다.
            log.error("AI service response error requestId={}", requestId, e)
            throw failed()
        }
    }

    /**
     * SSE(`text/event-stream`) 엔드포인트를 `done` 이벤트까지 읽고 그 data를 [done]으로 돌려준다. `delta`는 버린다.
     * 생성 클라이언트가 SSE를 못 읽어서 RestClient로 직접 읽는다. `error` 이벤트나 `done` 없는 종료는 ExpectedException이다.
     */
    fun <T : Any> stream(
        userId: Long,
        uri: String,
        body: Any,
        done: Class<T>,
    ): T =
        call(userId) { client ->
            val text =
                client
                    .post()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM)
                    .body(body)
                    .retrieve()
                    // String으로 읽으면 charset 없는 text/event-stream을 ISO-8859-1로 풀어 한글이 깨진다. SSE는 UTF-8이다.
                    .body(ByteArray::class.java)
                    ?.decodeToString()
                    .orEmpty()
            val events = parseSse(text)
            events.firstOrNull { it.name == "error" }?.let {
                val problem = Serializer.jacksonObjectMapper.readValue(it.data, Problem::class.java)
                log.warn("AI stream error code={} retryable={}", problem.code, problem.retryable)
                throw fromProblem(problem)
            }
            val doneEvent = events.lastOrNull { it.name == "done" }
            if (doneEvent == null) {
                log.error("AI stream ended without done event uri={}", uri)
                throw failed()
            }
            runCatching { Serializer.jacksonObjectMapper.readValue(doneEvent.data, done) }.getOrElse {
                log.error("AI stream done event is not readable uri={}", uri, it)
                throw failed()
            }
        }

    private fun fromProblem(
        e: RestClientResponseException,
        requestId: String,
    ): ExpectedException =
        toException(e.statusCode.value(), runCatching { e.getResponseBodyAs(Problem::class.java) }.getOrNull(), requestId)

    /** AI 서비스 오류를 ExpectedException으로 바꾼다. HTTP 오류 응답과 SSE `error` 이벤트가 같은 규칙을 쓴다 (ai ADR 0002 §6). */
    fun toException(
        status: Int,
        problem: Problem?,
        requestId: String? = null,
    ): ExpectedException {
        log.warn("AI service error status={} code={} retryable={} requestId={}", status, problem?.code, problem?.retryable, requestId)
        if (problem == null) {
            // 게이트웨이처럼 AI 서비스 앞단이 Problem Details 없이 응답한 경우
            return if (status in RETRYABLE_STATUS) unavailable() else failed()
        }
        return fromProblem(problem)
    }

    private fun fromProblem(problem: Problem): ExpectedException =
        when {
            problem.code == "CONTENT_BLOCKED" ->
                ExpectedException("요청한 내용은 처리할 수 없습니다. 내용을 바꿔 다시 시도해 주세요.", HttpStatus.UNPROCESSABLE_ENTITY)
            problem.code == "UPSTREAM_TIMEOUT" -> timeout()
            problem.retryable -> unavailable()
            else -> failed()
        }

    private fun unavailable() = ExpectedException("AI 서비스를 잠시 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.SERVICE_UNAVAILABLE)

    private fun timeout() = ExpectedException("AI 응답이 지연되고 있습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.GATEWAY_TIMEOUT)

    fun failed() = ExpectedException("AI 처리에 실패했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)

    companion object {
        const val USER_ID_HEADER = "X-User-Id"
        const val REQUEST_ID_HEADER = "X-Request-Id"

        // 429 요청 한도 초과, 502·503·504 게이트웨이·일시 장애
        private val RETRYABLE_STATUS = setOf(429, 502, 503, 504)
    }
}

/** 생성 모델 JSON에 회원 언어(`language: "ko"|"en"|"ja"`)를 덧붙인다. AI 서비스가 아직 모르는 필드는 무시한다. */
fun withLanguage(
    payload: Any,
    language: MemberLanguage,
): ObjectNode = Serializer.jacksonObjectMapper.valueToTree<ObjectNode>(payload).put("language", language.code)
