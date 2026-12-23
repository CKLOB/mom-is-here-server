package com.cklob.momishere.domain.calendar

import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import java.net.http.HttpClient
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap

/** 기상청 단기예보 공공 API 설정 (ADR 0020). serviceKey는 환경 변수로만 넣는다. */
@ConfigurationProperties("weather.kma")
data class KmaWeatherProperties(
    val baseUrl: String = "https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0",
    // 공공데이터포털 일반 인증키(Decoding). 비어 있으면 날씨 조회는 null을 반환한다.
    val serviceKey: String = "",
    val connectTimeout: Duration = Duration.ofSeconds(2),
    val readTimeout: Duration = Duration.ofSeconds(5),
    val cacheTtl: Duration = Duration.ofHours(1),
)

/**
 * 기상청 단기예보 공공 API(getVilageFcst) 기반 WeatherProvider 구현 (ADR 0020).
 *
 * - `WEATHER_KMA_SERVICE_KEY`가 비어 있으면 외부 호출과 캐시 조회 없이 null을 반환한다.
 * - 지역(정규화 시도코드)·시간(KST 시 단위)별로 Redis에 캐시한다. Redis 오류 시 캐시를 건너뛴다(fail-open).
 * - 제공자 호출이 실패하면 1분 동안 그 지역을 다시 부르지 않는다. 미지원 지역 코드는 호출 전에 걸러져 실패로 치지 않는다.
 * - 외부 API 오류·타임아웃·미지원 지역 코드 시 예외를 전파하지 않고 null을 반환한다.
 */
@Component
class KmaWeatherProvider internal constructor(
    builder: RestClient.Builder,
    private val properties: KmaWeatherProperties,
    private val redis: StringRedisTemplate,
    private val objectMapper: ObjectMapper,
    private val clock: Clock,
) : WeatherProvider {
    @Autowired
    constructor(
        builder: RestClient.Builder,
        properties: KmaWeatherProperties,
        redis: StringRedisTemplate,
        objectMapper: ObjectMapper,
    ) : this(builder, properties, redis, objectMapper, Clock.system(KMA_ZONE))

    private val log = LoggerFactory.getLogger(javaClass)

    private val restClient: RestClient? =
        if (properties.serviceKey.isBlank() || properties.baseUrl.isBlank()) {
            if (properties.serviceKey.isBlank()) {
                log.warn("WEATHER_KMA_SERVICE_KEY가 비어 있어 날씨 조회가 항상 null을 반환합니다")
            }
            null
        } else {
            val httpClient = HttpClient.newBuilder().connectTimeout(properties.connectTimeout).build()
            builder
                .baseUrl(properties.baseUrl)
                .requestFactory(JdkClientHttpRequestFactory(httpClient).apply { setReadTimeout(properties.readTimeout) })
                .build()
        }

    // 실패는 Redis가 아니라 메모리에 둔다. Redis가 죽어도 동작하고, 장애 때 Redis 타임아웃을 더 기다리지 않는다.
    // ponytail: 인스턴스마다 따로 기억한다. 키는 지원 지역 수만큼만 늘어난다. 인스턴스가 많아지면 Redis로 옮긴다.
    private val retryAfter = ConcurrentHashMap<String, Instant>()

    override fun getForecast(regionCode: String): WeatherForecast? {
        val client = restClient ?: return null
        val grid =
            KmaRegionGrid.resolve(regionCode) ?: run {
                log.debug("Unsupported weather regionCode={}", regionCode)
                return null
            }

        val nowKst = ZonedDateTime.now(clock).withZoneSameInstant(KMA_ZONE)
        val cacheKey = cacheKey(grid.canonicalCode, nowKst)

        readCache(cacheKey)?.let { cached ->
            return WeatherForecast(
                regionCode = regionCode,
                summary = cached.summary,
                temperatureCelsius = cached.temperatureCelsius,
                precipitationProbability = cached.precipitationProbability,
                todayMaxCelsius = cached.todayMaxCelsius,
                todayMinCelsius = cached.todayMinCelsius,
            )
        }

        if (retryAfter[grid.canonicalCode]?.isAfter(clock.instant()) == true) return null
        val parsed =
            fetchFromKma(client, grid, nowKst) ?: run {
                retryAfter[grid.canonicalCode] = clock.instant() + FAILURE_TTL
                return null
            }
        writeCache(cacheKey, parsed)

        return WeatherForecast(
            regionCode = regionCode,
            summary = parsed.summary,
            temperatureCelsius = parsed.temperatureCelsius,
            precipitationProbability = parsed.precipitationProbability,
            todayMaxCelsius = parsed.todayMaxCelsius,
            todayMinCelsius = parsed.todayMinCelsius,
        )
    }

    private fun fetchFromKma(
        client: RestClient,
        grid: KmaGrid,
        nowKst: ZonedDateTime,
    ): ParsedWeather? {
        val base = resolveKmaBaseDateTime(nowKst)
        val body =
            try {
                client
                    .get()
                    .uri { uriBuilder ->
                        uriBuilder
                            .path("/getVilageFcst")
                            .queryParam("serviceKey", "{serviceKey}")
                            .queryParam("pageNo", "1")
                            .queryParam("numOfRows", NUM_OF_ROWS)
                            .queryParam("dataType", "JSON")
                            .queryParam("base_date", base.baseDate)
                            .queryParam("base_time", base.baseTime)
                            .queryParam("nx", grid.nx)
                            .queryParam("ny", grid.ny)
                            .build(mapOf("serviceKey" to properties.serviceKey))
                    }.retrieve()
                    .body(String::class.java)
            } catch (e: RestClientResponseException) {
                // serviceKey가 쿼리 파라미터에 포함되므로 URL이나 예외 메시지 원문 대신 상태 코드와 격자 정보만 남긴다.
                log.warn("KMA weather API HTTP error status={} region={}", e.statusCode.value(), grid.canonicalCode)
                return null
            } catch (e: RestClientException) {
                log.warn("KMA weather API request failed type={} region={}", e.javaClass.simpleName, grid.canonicalCode)
                return null
            }

        if (body.isNullOrBlank()) return null
        return parseResponseBody(body, grid.canonicalCode, nowKst)
    }

    private fun parseResponseBody(
        body: String,
        canonicalCode: String,
        nowKst: ZonedDateTime,
    ): ParsedWeather? {
        val root =
            try {
                objectMapper.readTree(body)
            } catch (e: Exception) {
                log.warn("KMA weather API returned non-JSON body type={} region={}", e.javaClass.simpleName, canonicalCode)
                return null
            }

        val response = root.path("response")
        val resultCode = response.path("header").path("resultCode").asText("")
        if (resultCode != RESULT_CODE_OK) {
            log.warn("KMA weather API returned resultCode={} region={}", resultCode, canonicalCode)
            return null
        }

        val itemNode = response.path("body").path("items").path("item")
        if (!itemNode.isArray) return null

        val items =
            itemNode.map { node ->
                KmaForecastItem(
                    category = node.path("category").asText(null),
                    fcstDate = node.path("fcstDate").asText(null),
                    fcstTime = node.path("fcstTime").asText(null),
                    fcstValue = node.path("fcstValue").asText(null),
                )
            }
        return parseKmaForecast(items, nowKst)
    }

    private fun readCache(cacheKey: String): ParsedWeather? =
        try {
            val raw = redis.opsForValue().get(cacheKey) ?: return null
            objectMapper.readValue(raw, ParsedWeather::class.java)
        } catch (e: Exception) {
            log.warn("Weather cache read failed key={} type={}", cacheKey, e.javaClass.simpleName)
            null
        }

    private fun writeCache(
        cacheKey: String,
        weather: ParsedWeather,
    ) {
        try {
            val serialized = objectMapper.writeValueAsString(weather)
            redis.opsForValue().set(cacheKey, serialized, properties.cacheTtl)
        } catch (e: Exception) {
            log.warn("Weather cache write failed key={} type={}", cacheKey, e.javaClass.simpleName)
        }
    }

    private fun cacheKey(
        canonicalCode: String,
        nowKst: ZonedDateTime,
    ): String = "weather:kma:forecast:$canonicalCode:${kmaCacheBucket(nowKst)}"

    private companion object {
        const val RESULT_CODE_OK = "00"

        val FAILURE_TTL: Duration = Duration.ofMinutes(1)

        // 시간당 약 12개 항목 기준 6시간 분량(72건)을 받아 현재 시각에 가장 가까운 예보 슬롯을 고른다.
        const val NUM_OF_ROWS = 72
    }
}
