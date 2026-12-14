package com.cklob.momishere.global.ai

import com.cklob.momishere.global.ai.client.models.GuideDone
import com.cklob.momishere.global.exception.ExpectedException
import com.sun.net.httpserver.HttpServer
import org.springframework.http.HttpStatus
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AiStreamTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }

    @AfterTest
    fun stop() = server.stop(0)

    private fun stream(body: String): GuideDone {
        server.createContext("/v1/guides") { exchange ->
            exchange.requestBody.readAllBytes()
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        val client =
            AiServiceClient(
                RestClient.builder(),
                AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "t"),
            )
        return client.stream(1L, "/v1/guides", mapOf("question" to "q", "style" to "gentle"), GuideDone::class.java)
    }

    @Test
    fun `delta는 버리고 done 이벤트를 읽는다`() {
        val done =
            stream(
                "event: delta\ndata: {\"text\":\"안\"}\n\n" +
                    "event: done\ndata: {\"supplies\":[\"세제\"],\"steps\":[\"씻는다\"],\"checklist\":[],\"sources\":[],\"taskCandidates\":[]}\n\n",
            )

        assertEquals(listOf("세제"), done.supplies)
        assertEquals(listOf("씻는다"), done.steps)
    }

    @Test
    fun `error 이벤트는 Problem의 retryable로 분기한다`() {
        val e =
            assertFailsWith<ExpectedException> {
                stream(
                    "event: delta\ndata: {\"text\":\"안\"}\n\n" +
                        "event: error\ndata: {\"title\":\"t\",\"status\":503,\"detail\":\"d\",\"code\":\"UPSTREAM_ERROR\",\"retryable\":true}\n\n",
                )
            }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
    }

    @Test
    fun `done 없이 끝나면 502다`() {
        val e = assertFailsWith<ExpectedException> { stream("event: delta\ndata: {\"text\":\"안\"}\n\n") }

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
    }

    @Test
    fun `주석과 여러 줄 data를 처리한다`() {
        val events = parseSse(": ping\n\nevent: delta\ndata: a\ndata: b\n\n")

        assertEquals(listOf(SseEvent("delta", "a\nb")), events)
    }
}
