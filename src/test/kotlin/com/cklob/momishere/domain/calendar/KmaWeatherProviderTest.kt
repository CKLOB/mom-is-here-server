package com.cklob.momishere.domain.calendar

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.sun.net.httpserver.HttpServer
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.slf4j.LoggerFactory
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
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
        clock: Clock = fixedClock,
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
        clock = clock,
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
    fun `서비스 키가 비어 있으면 생성 시 경고 로그를 한 번 남기고 키 값은 남기지 않는다`() {
        val logs = ListAppender<ILoggingEvent>().apply { start() }
        val logger = LoggerFactory.getLogger(KmaWeatherProvider::class.java) as Logger
        logger.addAppender(logs)
        try {
            provider(serviceKey = "")
        } finally {
            logger.detachAppender(logs)
        }

        assertEquals(1, logs.list.size)
        val message = logs.list.single().formattedMessage
        assertTrue(message.contains("WEATHER_KMA_SERVICE_KEY"))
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
            """{"summary":"구름 많음","temperatureCelsius":4.5,"precipitationProbability":null,"todayMaxCelsius":null,"todayMinCelsius":null}""",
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
    fun `강수확률·최고·최저 기온 필드가 없는 구버전 캐시 JSON도 오류 없이 읽고 새 필드는 null이다`() {
        respond(200, successBody)
        given(values.get("weather:kma:forecast:11:2026121808"))
            .willReturn("""{"summary":"맑음","temperatureCelsius":7.0}""")

        val forecast = provider().getForecast("11")

        assertEquals(WeatherForecast(regionCode = "11", summary = "맑음", temperatureCelsius = 7.0), forecast)
        assertNull(forecast?.precipitationProbability)
        assertNull(forecast?.todayMaxCelsius)
        assertNull(forecast?.todayMinCelsius)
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
            """{"summary":"구름 많음","temperatureCelsius":4.5,"precipitationProbability":null,"todayMaxCelsius":null,"todayMinCelsius":null}""",
            Duration.ofHours(1),
        )
    }

    @Test
    fun `강수확률과 오늘 최고·최저 기온이 응답에 있으면 그대로 반환하고 캐시한다`() {
        respond(
            200,
            """
            {
              "response": {
                "header": { "resultCode": "00", "resultMsg": "NORMAL_SERVICE" },
                "body": {
                  "items": {
                    "item": [
                      { "category": "TMP", "fcstDate": "20261218", "fcstTime": "0900", "fcstValue": "4.5" },
                      { "category": "SKY", "fcstDate": "20261218", "fcstTime": "0900", "fcstValue": "3" },
                      { "category": "PTY", "fcstDate": "20261218", "fcstTime": "0900", "fcstValue": "0" },
                      { "category": "POP", "fcstDate": "20261218", "fcstTime": "0900", "fcstValue": "60" },
                      { "category": "TMX", "fcstDate": "20261218", "fcstTime": "1500", "fcstValue": "8.0" },
                      { "category": "TMN", "fcstDate": "20261218", "fcstTime": "0600", "fcstValue": "-2.0" }
                    ]
                  }
                }
              }
            }
            """.trimIndent(),
        )

        val forecast = provider().getForecast("11")

        assertEquals(
            WeatherForecast(
                regionCode = "11",
                summary = "구름 많음",
                temperatureCelsius = 4.5,
                precipitationProbability = 60,
                todayMaxCelsius = 8.0,
                todayMinCelsius = -2.0,
            ),
            forecast,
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
            """{"summary":"구름 많음","temperatureCelsius":4.5,"precipitationProbability":null,"todayMaxCelsius":null,"todayMinCelsius":null}""",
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

    @Test
    fun `제공자가 실패하면 1분 동안 그 지역은 다시 부르지 않고 1분 뒤에 다시 부른다`() {
        respond(500, "internal error")
        val clock = MutableClock(fixedClock.instant())
        val provider = provider(clock = clock)

        assertNull(provider.getForecast("11"))
        clock.now += Duration.ofSeconds(59)
        assertNull(provider.getForecast("서울"))
        assertEquals(1, requestCount.get())

        assertNull(provider.getForecast("서울 마포구"))
        assertEquals(2, requestCount.get())

        clock.now += Duration.ofSeconds(1)
        assertNull(provider.getForecast("11"))
        assertEquals(3, requestCount.get())
    }

    @Test
    fun `지원하지 않는 지역은 실패로 기억하지 않아 다른 지역 조회에 영향이 없다`() {
        respond(200, successBody)
        val provider = provider()

        assertNull(provider.getForecast("UNKNOWN"))

        assertEquals(4.5, provider.getForecast("11")?.temperatureCelsius)
    }

    @Test
    fun `실패를 기억하는 동안에도 Redis에 성공 예보가 있으면 그것을 돌려준다`() {
        respond(500, "internal error")
        val provider = provider()
        assertNull(provider.getForecast("11"))
        given(values.get("weather:kma:forecast:11:2026121808"))
            .willReturn("""{"summary":"맑음","temperatureCelsius":7.0}""")

        assertEquals("맑음", provider.getForecast("11")?.summary)
    }

    @Test
    fun `Redis가 죽어도 제공자 실패를 기억하고 실패 때 Redis에 쓰지 않는다`() {
        respond(500, "internal error")
        given(redis.opsForValue()).willThrow(RuntimeException("redis down"))
        val provider = provider()

        assertNull(provider.getForecast("11"))
        assertNull(provider.getForecast("11"))

        assertEquals(1, requestCount.get())
        // 요청마다 캐시 조회 한 번뿐이다. 실패를 Redis에 쓰면 장애 때 Redis 타임아웃을 한 번 더 기다린다.
        verify(redis, times(2)).opsForValue()
    }

    private class MutableClock(
        var now: Instant,
    ) : Clock() {
        override fun instant(): Instant = now

        override fun getZone(): ZoneId = KMA_ZONE

        override fun withZone(zone: ZoneId): Clock = this
    }
}
