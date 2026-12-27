package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.sun.net.httpserver.HttpServer
import jakarta.validation.Validation
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.`when`
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ME = 1L
private const val NUMBER = "01012345678"
private val CALL = ActionCommand("AI_CALL", device = DeviceValues(name = "민수", body = "나 30분 늦어"))
private val FOUND = DeviceResultReqDto(DeviceResult.SUCCESS, phoneNumber = "010-1234-5678")

/** AI가 대신 거는 전화 (#291). 업체는 로컬 HTTP 서버로 흉내 낸다. */
class PhoneCallTest {
    private data class Received(
        val method: String,
        val path: String,
        val key: String?,
        val auth: String?,
        val length: String?,
        val body: String,
    )

    private var now = Instant.parse("2026-12-28T00:00:00Z")
    private val clock =
        object : Clock() {
            override fun instant() = now

            override fun getZone(): ZoneId = KST

            override fun withZone(zone: ZoneId) = this
        }
    private val received = mutableListOf<Received>()
    private val answers = mutableMapOf<String, Pair<Int, String>>()
    private val vendor =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val body = exchange.requestBody.readBytes().decodeToString()
                val headers = exchange.requestHeaders
                val uri = exchange.requestURI.toString()
                received +=
                    Received(
                        exchange.requestMethod,
                        uri,
                        headers.getFirst("Idempotency-Key"),
                        headers.getFirst("Authorization"),
                        headers.getFirst("Content-Length"),
                        body,
                    )
                val (status, text) = answers["${exchange.requestMethod} $uri"] ?: (500 to "{}")
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, text.toByteArray().size.toLong())
                exchange.responseBody.use { it.write(text.toByteArray()) }
            }
            start()
        }
    private val properties =
        PhoneCallProperties(
            enabled = true,
            baseUrl = "http://127.0.0.1:${vendor.address.port}",
            apiKey = "key",
            accountId = "AC1",
            agentId = "agent",
            fromNumber = "07011112222",
            allowedNumbers = setOf("010-1234-5678"),
            dailyLimit = 2,
        )
    private val actions = FakeActions()
    private val requests = FakeRequests()
    private val notifications = mock(NotificationService::class.java)
    private val members = mock(MemberService::class.java)
    private var service = service(properties)
    private var count = 0

    private fun service(phoneCall: PhoneCallProperties): AiActionService {
        val validator = Validation.buildDefaultValidatorFactory().validator
        val events = EventActions(mock(CalendarService::class.java), validator, clock)
        val tasks = TaskActions(mock(RoutineService::class.java), validator, clock)
        return AiActionService(
            actionRepository = actions,
            requestRepository = requests,
            handlers = listOf(events, tasks),
            eventOrTaskPicker = EventOrTaskPicker(events, tasks, clock),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            properties = AiActionProperties(enabled = true, device = true),
            phoneCall = phoneCall,
            clock = clock,
        )
    }

    private fun flush(phoneCall: PhoneCallProperties = properties) =
        PhoneCallWorker(
            actions,
            service,
            PhoneCallClient(RestClient.builder(), properties, jacksonObjectMapper()),
            phoneCall,
            notifications,
            members,
            TransactionTemplate(InMemoryTransactionManager()),
            clock,
        ).flush()

    init {
        `when`(members.findDisplayName(ME)).thenReturn("하민")
        `when`(members.findLanguage(ME)).thenReturn(MemberLanguage.KO)
        answers["POST /accounts/AC1/calls"] = 201 to """{"callId":"CA1","status":"queued","to":"$NUMBER"}"""
    }

    @AfterTest
    fun stop() = vendor.stop(0)

    private fun say(command: ActionCommand = CALL): ActionResult {
        now = now.plusSeconds(1)
        return service.execute(ME, "r${count++}", listOf(command), DeviceCapability.entries.toSet()).single()
    }

    private fun confirmed(): Long = requireNotNull(say().actionId).also { service.confirm(ME, it) }

    private fun calling(): Long = confirmed().also { service.reportDevice(ME, it, FOUND) }

    private fun status(
        status: String,
        events: String = "",
    ) {
        answers["GET /accounts/AC1/calls/CA1"] = 200 to """{"callId":"CA1","status":"$status"}"""
        answers["GET /accounts/AC1/calls/CA1/live-events"] = 200 to """{"data":[$events],"hasMore":false}"""
    }

    private fun line(
        role: String,
        text: String,
    ) = """{"id":"1","event":"transcript.final","detail":{"role":"$role","text":"$text"}}"""

    private fun placed() = received.filter { it.method == "POST" }

    private fun notices() = mockingDetails(notifications).invocations.filter { it.method.name == "saveNotice" }.map { it.arguments[2] }

    @Test
    fun `누구에게 무엇을 전할지 묻고 폰이 번호를 찾은 뒤에만 건다`() {
        val asked = say()
        assertEquals(ActionStatus.NEEDS_CONFIRM, asked.status)
        assertEquals("'민수'에게 AI가 전화해서 전할까요? 내용: 나 30분 늦어", asked.text)
        val id = requireNotNull(asked.actionId)

        val waiting = service.confirm(ME, id)
        assertEquals(ActionStatus.WAITING_DEVICE, waiting.status)
        assertEquals(ActionKind.AI_CALL to "민수", waiting.device?.let { it.kind to it.name })
        flush()
        assertTrue(received.isEmpty())

        val calling = service.reportDevice(ME, id, FOUND)
        assertEquals(ActionStatus.WAITING_DEVICE, calling.status)
        assertEquals("'민수' 전화를 AI가 걸고 있어요. 끝나면 알려 드릴게요.", calling.text)
        // 폰이 다시 할 일은 없다.
        assertNull(calling.device)
        assertEquals(id, calling.actionId)
    }

    @Test
    fun `녹음하지 않게 걸고 상대가 한 말을 그대로 알린 뒤 번호와 전할 말을 지운다`() {
        val id = calling()
        flush()
        val request = placed().single()
        val body = jacksonObjectMapper().readTree(request.body)
        assertEquals("Bearer key", request.auth)
        assertNotNull(request.length)
        assertEquals(NUMBER to "07011112222", body["To"].asText() to body["From"].asText())
        assertEquals("agent", body["AgentId"].asText())
        assertFalse(body["Record"].asBoolean(true))
        val variables = body["CallContext"]["Variables"]
        assertEquals(listOf("하민", "민수", "나 30분 늦어"), listOf("owner_name", "target_name", "message").map { variables[it].asText() })
        // 전할 말은 지시에 섞지 않는다.
        assertFalse("30분" in body["CallContext"]["Instruction"].asText())

        status("in-progress")
        flush()
        // 끝났지만 아직 다 받아 적지 않았다.
        status("completed", line("user", "응 알겠어"))
        flush()
        assertEquals(ActionStatus.WAITING_DEVICE, service.findDeviceResult(ME, id).status)
        assertTrue(notices().isEmpty())

        val ended = """{"id":"9","event":"stream.ended","detail":{"reason":"completed"}}"""
        status("completed", listOf(line("agent", "늦는대요"), line("user", "응 알겠어"), line("user", "먼저 갈게"), ended).joinToString(","))
        flush()
        flush()
        val done = service.findDeviceResult(ME, id)
        assertEquals(ActionStatus.DONE, done.status)
        assertEquals("'민수': 통화했어요. 상대가 한 말: \"응 알겠어 먼저 갈게\"", done.text)
        assertEquals(listOf<Any>(done.text), notices())
        assertEquals(1, placed().size)
        val device =
            assertNotNull(
                actions.rows
                    .single()
                    .detail
                    ?.device,
            )
        assertNull(device.call?.number)
        assertNull(device.command.body)
        assertEquals(NotificationKind.AI, mockingDetails(notifications).invocations.first { it.method.name == "saveNotice" }.arguments[3])
    }

    @Test
    fun `받지 않거나 말이 없으면 전했다고 하지 않는다`() {
        val missed = calling()
        flush()
        status("no-answer")
        flush()
        val result = service.findDeviceResult(ME, missed)
        assertEquals(ActionStatus.FAILED, result.status)
        assertTrue("받지 않아서 전하지 못했어요" in result.text)

        val silent = calling()
        flush()
        status("completed", """{"id":"9","event":"stream.ended"}""")
        flush()
        assertTrue("확인하지 못했어요" in service.findDeviceResult(ME, silent).text)
    }

    @Test
    fun `업체가 잠깐 안 되면 같은 키로 다시 걸고 거절하면 끝낸다`() {
        val ok = answers.getValue("POST /accounts/AC1/calls")
        val id = calling()
        answers["POST /accounts/AC1/calls"] = 503 to "{}"
        flush()
        answers["POST /accounts/AC1/calls"] = 429 to "{}"
        flush()
        answers["POST /accounts/AC1/calls"] = ok
        flush()
        assertEquals(3, placed().size)
        assertEquals(1, placed().map { assertNotNull(it.key) }.toSet().size)
        assertEquals(ActionStatus.WAITING_DEVICE, service.findDeviceResult(ME, id).status)

        val refused = calling()
        answers["POST /accounts/AC1/calls"] = 422 to "{}"
        flush()
        assertEquals(ActionStatus.FAILED, service.findDeviceResult(ME, refused).status)
        assertEquals(2, placed().map { it.key }.toSet().size)
    }

    @Test
    fun `허용하지 않은 번호와 긴급번호와 늦게 온 번호에는 걸지 않는다`() {
        fun reported(number: String?) =
            service.reportDevice(ME, confirmed(), DeviceResultReqDto(DeviceResult.SUCCESS, phoneNumber = number))
        assertTrue("허용한 번호" in reported("010-9999-8888").text)
        listOf("119", "112", "060-700-1234", "1588-1234", "+1 212 555 0100", null).forEach {
            assertTrue("긴급번호나 유료 번호" in reported(it).text, "$it")
        }
        val late = confirmed()
        now = now.plus(Duration.ofMinutes(3))
        assertEquals(ActionStatus.FAILED, service.reportDevice(ME, late, FOUND).status)
        flush()
        assertTrue(received.isEmpty())
    }

    @Test
    fun `하루 횟수를 넘기면 걸지 않는다`() {
        repeat(2) { calling() }
        val third = service.reportDevice(ME, confirmed(), FOUND)
        assertEquals(ActionStatus.NOT_ALLOWED, third.status)
        assertTrue("횟수" in third.text)
        assertEquals(2, actions.rows.count { it.state == AiActionState.CALLING })
    }

    @Test
    fun `설정이 없거나 꺼졌으면 묻지도 걸지도 않는다`() {
        listOf(PhoneCallProperties(), properties.copy(enabled = false), properties.copy(apiKey = "")).forEach {
            service = service(it)
            assertEquals(ActionStatus.INVALID, say().status)
        }
        service = service(properties)
        val id = calling()
        flush(properties.copy(enabled = false))
        assertTrue(received.isEmpty())
        assertEquals(ActionStatus.FAILED, service.findDeviceResult(ME, id).status)
        // 허용한 번호가 없으면 아무 데도 걸지 않는다.
        assertFalse(properties.copy(allowedNumbers = emptySet()).allows(NUMBER))
    }

    @Test
    fun `끝까지 알 수 없으면 확인하지 못했다고 한다`() {
        val id = calling()
        flush()
        now = now.plus(PHONE_CALL_WINDOW)
        flush()
        val result = service.findDeviceResult(ME, id)
        assertEquals(ActionStatus.FAILED, result.status)
        assertTrue("확인하지 못했어요" in result.text)
        assertNull(
            actions.rows
                .single()
                .detail
                ?.device
                ?.call
                ?.number,
        )
    }

    @Test
    fun `번호와 전할 말은 글로 바꿔도 보이지 않는다`() {
        assertFalse("1234" in FOUND.toString())
        assertFalse(NUMBER in PhoneCall(NUMBER, now, said = "비밀").toString())
        assertFalse("key" in properties.toString())
    }
}
