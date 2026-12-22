package com.cklob.momishere.domain.calendar

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.sun.net.httpserver.HttpServer
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KmaWeatherProviderTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val baseUrl = "http://127.0.0.1:${server.address.port}"
    private val objectMapper = jacksonObjectMapper()
    private val fixedClock = Clock.fixed(Instant.parse("2026-12-18T08:15:00+09:00"), KMA_ZONE)

    private val redis = mock(StringRedisTemplate::class.java)

    @Suppress("UNCHECKED_CAST")
    private val values = mock(ValueOperations::class.java) as ValueOperations<String, String>

    private val requestCount = AtomicInteger(0)
    private var lastRawQuery: String? = null

    init {
        given(redis.opsForValue()).willReturn(values)
    }

    @AfterTest
    fun stop() = server.stop(0)

    private fun respond(
        status: Int,
        body: String,
        contentType: String = "application/json",
        delay: Duration = Duration.ZERO,
    ) {
        server.createContext("/getVilageFcst") { exchange ->
            requestCount.incrementAndGet()
            lastRawQuery = exchange.requestURI.rawQuery
            if (!delay.isZero) {
                Thread.sleep(delay.toMillis())
            }
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", contentType)
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    private fun provider(
        serviceKey: String = "test+key/with=chars",
        readTimeout: Duration = Duration.ofSeconds(5),
    ) = KmaWeatherProvider(
        builder = RestClient.builder(),
        properties =
            KmaWeatherProperties(
                baseUrl = baseUrl,
                serviceKey = serviceKey,
                readTimeout = readTimeout,
                cacheTtl = Duration.ofHours(1),
            ),
        redis = redis,
        objectMapper = objectMapper,
        clock = fixedClock,
    )

    private val successBody =
        """
        {
          "response": {
            "header": { "resultCode": "00", "resultMsg": "NORMAL_SERVICE" },
            "body": {
              "items": {
                "item": [
                  { "category": "TMP", "fcstDate": "20261218", "fcstTime": "0900", "fcstValue": "4.5" },
                  { "category": "SKY", "fcstDate": "20261218", "fcstTime": "0900", "fcstValue": "3" },
                  { "category": "PTY", "fcstDate": "20261218", "fcstTime": "0900", "fcstValue": "0" }
                ]
              }
            }
          }
        }
        """.trimIndent()

    @Test
    fun `서비스 키가 비어 있으면 외부 호출과 캐시 조회 없이 null을 반환한다`() {
        respond(200, successBody)

        assertNull(provider(serviceKey = "").getForecast("11"))
        assertEquals(0, requestCount.get())
        verify(redis, never()).opsForValue()
    }

    @Test
    fun `지원하지 않는 지역 코드는 외부 호출 없이 null을 반환한다`() {
        respond(200, successBody)

        assertNull(provider().getForecast("UNKNOWN"))
        assertEquals(0, requestCount.get())
    }

    @Test
    fun `캐시 미스면 기상청 API를 호출해 예보를 반환하고 Redis에 1시간 캐시한다`() {
        respond(200, successBody)

        val forecast = provider().getForecast("11")

        assertEquals(WeatherForecast(regionCode = "11", summary = "구름 많음", temperatureCelsius = 4.5), forecast)
        assertEquals(1, requestCount.get())
        val query = requireNotNull(lastRawQuery)
        assertTrue(query.contains("serviceKey=test%2Bkey%2Fwith%3Dchars"), "query=$query")
        assertTrue(query.contains("base_date=20261218"), "query=$query")
        assertTrue(query.contains("base_time=0800"), "query=$query")
        assertTrue(query.contains("nx=60"), "query=$query")
        assertTrue(query.contains("ny=127"), "query=$query")
        assertTrue(query.contains("dataType=JSON"), "query=$query")

        verify(values).set(
            "weather:kma:forecast:11:2026121808",
            """{"summary":"구름 많음","temperatureCelsius":4.5}""",
            Duration.ofHours(1),
        )
    }

    @Test
    fun `같은 시도·시간대 캐시가 있으면 외부 호출 없이 요청한 regionCode로 응답한다`() {
        respond(200, successBody)
        given(values.get("weather:kma:forecast:11:2026121808"))
            .willReturn("""{"summary":"맑음","temperatureCelsius":7.0}""")

        val forecast = provider().getForecast("SEOUL")

        assertEquals(WeatherForecast(regionCode = "SEOUL", summary = "맑음", temperatureCelsius = 7.0), forecast)
        assertEquals(0, requestCount.get())
    }

    @Test
    fun `구군 단위 regionCode는 해당 구 격자로 기상청을 호출하고 정규화 격자 키로 캐시한다`() {
        respond(200, successBody)

        val forecast = provider().getForecast("서울 마포구")

        assertEquals(WeatherForecast(regionCode = "서울 마포구", summary = "구름 많음", temperatureCelsius = 4.5), forecast)
        assertEquals(1, requestCount.get())
        val query = requireNotNull(lastRawQuery)
        assertTrue(query.contains("nx=58"), "query=$query")
        assertTrue(query.contains("ny=127"), "query=$query")

        verify(values).set(
            "weather:kma:forecast:11:58:127:2026121808",
            """{"summary":"구름 많음","temperatureCelsius":4.5}""",
            Duration.ofHours(1),
        )
    }

    @Test
    fun `Redis 조회·저장 오류가 나도 기상청 API 결과를 그대로 반환한다`() {
        respond(200, successBody)
        given(values.get("weather:kma:forecast:11:2026121808")).willThrow(RuntimeException("redis down"))

        val forecast = provider().getForecast("11")

        assertEquals(WeatherForecast(regionCode = "11", summary = "구름 많음", temperatureCelsius = 4.5), forecast)
        assertEquals(1, requestCount.get())
    }

    @Test
    fun `기상청 결과 코드가 00이 아니면 null을 반환하고 캐시하지 않는다`() {
        respond(
            200,
            """{"response":{"header":{"resultCode":"03","resultMsg":"NO_DATA"},"body":{"items":""}}}""",
        )

        assertNull(provider().getForecast("11"))
        verify(values, never()).set(
            "weather:kma:forecast:11:2026121808",
            """{"summary":"구름 많음","temperatureCelsius":4.5}""",
            Duration.ofHours(1),
        )
    }

    @Test
    fun `외부 API HTTP 오류나 XML 응답이나 타임아웃이면 null을 반환한다`() {
        respond(500, "internal error")
        assertNull(provider().getForecast("11"))
    }

    @Test
    fun `비정상 XML 응답이면 null을 반환한다`() {
        respond(
            status = 200,
            body = "<OpenAPI_ServiceResponse><errMsg>SERVICE_KEY_IS_NOT_REGISTERED_ERROR</errMsg></OpenAPI_ServiceResponse>",
            contentType = "application/xml",
        )

        assertNull(provider().getForecast("11"))
    }

    @Test
    fun `읽기 타임아웃을 넘기면 null을 반환한다`() {
        respond(200, successBody, delay = Duration.ofMillis(300))

        assertNull(provider(readTimeout = Duration.ofMillis(50)).getForecast("11"))
    }
}
