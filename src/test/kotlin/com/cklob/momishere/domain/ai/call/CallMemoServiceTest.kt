package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.clone.CloneProfileItem
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.FindUsableProfileReqDto
import com.cklob.momishere.domain.ai.clone.ProfileCategory
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.exception.ExpectedException
import com.sun.net.httpserver.HttpServer
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.HttpStatus
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CallMemoServiceTest {
    private val repository = mock(AiCallMemoRepository::class.java)
    private val cloneService = mock(CloneService::class.java)
    private val now = Instant.parse("2026-12-23T00:00:00Z")
    private val cutoff = now - Duration.ofDays(90)

    // 경로별 응답. 없으면 AI 서비스처럼 404다.
    private val answers = mutableMapOf<String, Pair<Int, String>>()
    private val requests = mutableListOf<Pair<String, String?>>()
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                requests += exchange.requestURI.path to exchange.requestHeaders.getFirst(AiServiceClient.USER_ID_HEADER)
                val (status, body) = answers[exchange.requestURI.path] ?: (404 to """{"code":"NOT_FOUND"}""")
                val bytes = body.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            start()
        }

    private fun service(enabled: Boolean = true): CallMemoService {
        val aiProperties = AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "token")
        return CallMemoService(
            repository = repository,
            cloneService = cloneService,
            aiServiceClient = AiServiceClient(RestClient.builder(), aiProperties),
            properties = CallMemoProperties(enabled),
            aiProperties = aiProperties,
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )
    }

    @AfterTest
    fun stop() = server.stop(0)

    @Test
    fun `꺼져 있으면 저장하거나 가져오거나 이어 쓰지 않는다`() {
        val service = service(enabled = false)

        assertFalse(service.open(1L, 1L, null))
        assertEquals(emptyList(), service.findRecent(1L))
        verifyNoInteractions(repository)

        // 켰을 때 저장한 것은 계속 보관 기간에 맞춰 지운다.
        service.sync()
        verify(repository).deleteOld(cutoff, now - Duration.ofSeconds(60 + 1800 + 3600))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `끝난 통화만 채우고 빈 요약은 지우고 진행 중인 통화는 그대로 둔다`() {
        given(repository.findTop50BySummaryIsNullOrderByCreatedAtAsc()).willReturn(listOf(memo(1L), memo(2L), memo(3L)))
        answers["/v1/call-summaries/2"] = 200 to """{"summary":"","decisions":[]}"""
        answers["/v1/call-summaries/3"] = 200 to """{"summary":" 저녁을 정했다. ","decisions":[" 장보기 ",""," "],"later":1}"""

        service().sync()

        assertEquals((1..3).map { "/v1/call-summaries/$it" to "9" }, requests.toList())
        verify(repository).deletePending(2L)
        verify(repository).fill(3L, "저녁을 정했다.", listOf("장보기"))
        verify(repository, never()).deletePending(1L)
    }

    @Test
    fun `AI 서비스가 오류로 답하면 나머지를 부르지 않고 다음에 다시 본다`() {
        given(repository.findTop3ByMemberIdAndSummaryIsNullOrderByCreatedAtDesc(9L)).willReturn(listOf(memo(1L), memo(2L)))
        answers["/v1/call-summaries/1"] = 503 to ""

        assertEquals(emptyList(), service().list(9L))

        assertEquals(1, requests.size)
        verify(repository, never()).deletePending(1L)
    }

    @Test
    fun `쓸 수 없게 된 클론과의 통화는 이어 쓰지 않지만 목록에는 남긴다`() {
        val saved = listOf(memo(1L, "a", cloneId = 7L), memo(2L, "b", cloneId = 8L), memo(3L, "c"), memo(4L, "d"), memo(5L, "e"))
        given(repository.findTop50ByMemberIdAndSummaryIsNotNullAndCreatedAtAfterOrderByCreatedAtDesc(9L, cutoff)).willReturn(saved)
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(9L, 7L))).willReturn(emptyList())
        given(cloneService.findUsableProfile(FindUsableProfileReqDto(9L, 8L))).willReturn(
            listOf(CloneProfileItem(id = 1, category = ProfileCategory.ADVICE, summary = "요약", quote = "인용", questionNo = 1)),
        )

        assertEquals(listOf("b", "c", "d"), service().findRecent(9L).map { it.summary })
        assertEquals(5, service().list(9L).size)
    }

    @Test
    fun `본인 요약이 아니면 삭제가 404다`() {
        given(repository.deleteOwned(1L, 9L)).willReturn(1)

        service().delete(9L, 1L)

        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service().delete(8L, 1L) }.status)
    }

    private fun memo(
        callId: Long,
        summary: String? = null,
        cloneId: Long? = null,
    ) = AiCallMemo(callId = callId, memberId = 9L, cloneId = cloneId, summary = summary, createdAt = now)
}
