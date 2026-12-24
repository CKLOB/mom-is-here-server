package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.toResDto
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.TodayResDto
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.pattern.CycleSource
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.BriefingResponse
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.cklob.momishere.global.ai.client.models.BriefingItem as AiBriefingItem

class BriefingServiceImplTest {
    private val calls = mutableListOf<Pair<String, TxState>>()
    private val stored = mutableListOf<BriefingItem>()
    private val records = mutableListOf<BriefingSummary>()
    private val routines = mutableListOf<RoutineResDto>()
    private val events = mutableListOf<CalendarEventResDto>()
    private val completed = mutableListOf<Long>()
    private var calendarIntegrated = true
    private var manualEvents = false
    private var aiRequest: ((RestClient) -> Any?)? = null
    private var weather: WeatherForecast? = WeatherForecast("11", "비", 4.0)
    private var language = MemberLanguage.KO
    private var style = AiStyle.GENTLE
    private var now = at(9)
    private var nextItemId = 100L
    private var onAiCall: () -> Any? = { response(aiItem("우산 챙기기")) }

    private val repository =
        mock(BriefingItemRepository::class.java) { invocation ->
            calls += invocation.method.name to currentTxState()
            when (invocation.method.name) {
                "findAllByMemberIdAndBriefingDate" -> stored.toList()
                "saveAll" -> invocation.getArgument<List<BriefingItem>>(0).map { it.withId(nextItemId++) }.also { stored += it }
                "deleteAll" -> {
                    stored.removeAll(invocation.getArgument<List<BriefingItem>>(0))
                    null
                }
                "findById" -> Optional.ofNullable(stored.find { it.id == invocation.getArgument<Long>(0) })
                "save" -> invocation.getArgument<BriefingItem>(0)
                else -> null
            }
        }
    private val summaryRepository =
        mock(BriefingSummaryRepository::class.java) { invocation ->
            when (invocation.method.name) {
                "findByMemberIdAndBriefingDate" -> records.firstOrNull()
                "save" -> invocation.getArgument<BriefingSummary>(0).also { records += it }
                else -> null
            }
        }
    private val routineService =
        mock(RoutineService::class.java) { invocation ->
            when (invocation.method.name) {
                "listRoutines" -> routines.toList()
                "completeRoutine" -> {
                    val index = routines.indexOfFirst { it.id == invocation.getArgument<Long>(1) }
                    completed += routines[index].id
                    routines[index] = routines[index].copy(lastCompletedAt = now, nextDueAt = now.plus(Duration.ofDays(7)))
                    routines[index]
                }
                else -> null
            }
        }
    private val calendarService =
        mock(CalendarService::class.java) { invocation ->
            when (invocation.method.name) {
                "getToday" -> {
                    calls += "weather" to currentTxState()
                    TodayResDto(calendarIntegrated = calendarIntegrated, events = events.toList(), weather = weather)
                }
                else -> events.toList().takeIf { calendarIntegrated || manualEvents }
            }
        }
    private val aiServiceClient =
        mock(AiServiceClient::class.java) {
            calls += "ai" to currentTxState()
            aiRequest = it.getArgument(2)
            onAiCall()
        }
    private val clock =
        object : Clock() {
            override fun getZone(): ZoneId = ZONE

            override fun withZone(zone: ZoneId): Clock = this

            override fun instant(): Instant = now
        }
    private val transactionManager = InMemoryTransactionManager()

    // 운영의 회원 단위 advisory lock처럼 저장·갱신을 한 번에 하나씩만 한다.
    private val transactionTemplate =
        object : TransactionTemplate(transactionManager) {
            override fun <T : Any?> execute(action: TransactionCallback<T>): T? = synchronized(this) { super.execute(action) }
        }
    private val target =
        BriefingServiceImpl(
            briefingItemRepository = repository,
            briefingSummaryRepository = summaryRepository,
            routineService = routineService,
            calendarService = calendarService,
            aiStyleService = mock(AiStyleService::class.java) { style.toResDto() },
            memberService = mock(MemberService::class.java) { language },
            aiServiceClient = aiServiceClient,
            transactionTemplate = transactionTemplate,
            clock = clock,
        )
    private val service: BriefingService = transactionalProxy<BriefingService>(target, transactionManager)

    @Test
    fun `날씨와 AI는 트랜잭션 없이 부르고 잠금·재조회·저장만 쓰기 트랜잭션에서 한다`() {
        assertEquals(listOf("우산 챙기기"), titles())
        assertEquals(
            listOf(
                "lockByMemberId" to TxState.WRITABLE,
                "findAllByMemberIdAndBriefingDate" to TxState.WRITABLE,
                "weather" to TxState.NONE,
                "ai" to TxState.NONE,
                "lockByMemberId" to TxState.WRITABLE,
                "findAllByMemberIdAndBriefingDate" to TxState.WRITABLE,
                "saveAll" to TxState.WRITABLE,
            ),
            calls,
        )
    }

    @Test
    fun `연동하지 않은 회원이 직접 적은 일정은 브리핑 재료로 쓰지 않는다`() {
        calendarIntegrated = false
        weather = null
        events += event(1L, "장보기")

        assertEquals(emptyList(), titles())
        assertEquals(0, calls.count { it.first == "ai" })
    }

    @Test
    fun `직접 적은 일정을 AI에 쓰면 연동하지 않은 회원의 일정도 브리핑에 넣는다`() {
        calendarIntegrated = false
        manualEvents = true
        weather = null
        events += event(1L, "장보기")
        onAiCall = { response() }

        assertEquals(listOf("장보기"), titles())
        assertEquals(
            listOf("장보기"),
            requestToAi().path("events").map { it.path("title").asText() },
        )
    }

    @Test
    fun `연동하지 않은 회원의 브리핑 요청에는 일정을 비우지 않고 뺀다`() {
        calendarIntegrated = false
        events += event(1L, "장보기")

        titles()

        assertTrue(requestToAi().path("events").let { it.isMissingNode || it.isNull })
    }

    /** AI에 보낸 요청 본문. */
    private fun requestToAi(): JsonNode {
        var body = ByteArray(0)
        val client =
            RestClient
                .builder()
                .requestInterceptor { _, bytes, _ ->
                    body = bytes
                    throw IOException("sent")
                }.build()
        assertFailsWith<ResourceAccessException> { requireNotNull(aiRequest)(client) }
        return ObjectMapper().readTree(body)
    }

    @Test
    fun `AI를 기다리는 동안 다른 요청이 저장했으면 새로 저장하지 않고 그 브리핑을 돌려준다`() {
        onAiCall = {
            stored += item(title = "먼저 저장된 항목")
            response(aiItem("우산 챙기기"))
        }

        assertEquals(listOf("먼저 저장된 항목"), titles())
        assertEquals(0, calls.count { it.first == "saveAll" })
    }

    @Test
    fun `이미 브리핑이 있으면 날씨와 AI를 부르지 않는다`() {
        stored += item(title = "기존 항목")

        assertEquals(listOf("기존 항목"), titles())
        assertEquals(listOf("lockByMemberId", "findAllByMemberIdAndBriefingDate"), calls.map { it.first })
    }

    @Test
    fun `브리핑과 요약을 동시에 처음 조회해도 AI는 한 번만 부른다`() {
        val aiStarted = CompletableFuture<Unit>()
        val aiAnswer = CompletableFuture<BriefingResponse>()
        onAiCall = {
            aiStarted.complete(Unit)
            aiAnswer.get(10, TimeUnit.SECONDS)
        }
        val first = CompletableFuture.supplyAsync { target.getTodayBriefing(MEMBER_ID) }
        aiStarted.get(10, TimeUnit.SECONDS)
        val secondThread = CompletableFuture<Thread>()
        val second =
            CompletableFuture.supplyAsync {
                secondThread.complete(Thread.currentThread())
                target.getTodaySummary(MEMBER_ID)
            }
        // 두 번째 요청이 첫 요청의 결과를 기다리기 시작한 뒤에 AI 응답을 준다.
        val waiting = secondThread.get(10, TimeUnit.SECONDS)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (waiting.state != Thread.State.WAITING && !second.isDone && System.nanoTime() < deadline) Thread.sleep(1)
        aiAnswer.complete(response(aiItem("우산 챙기기")))

        assertEquals(listOf("우산 챙기기"), first.get(10, TimeUnit.SECONDS).map { it.title })
        assertEquals("AI 요약", second.get(10, TimeUnit.SECONDS).summary)
        assertEquals(1, calls.count { it.first == "ai" })
    }

    @Test
    fun `AI가 실패하면 규칙 결과를 저장한다`() {
        routines += routine(1, "빨래")
        events += event(5, "병원")
        failAi()

        assertEquals(
            setOf(BriefingSourceType.ROUTINE, BriefingSourceType.CALENDAR, BriefingSourceType.WEATHER),
            service.getTodayBriefing(MEMBER_ID).map { it.sourceType }.toSet(),
        )
        assertEquals("saveAll" to TxState.WRITABLE, calls.last())
    }

    @Test
    fun `AI 집안일 항목을 이름으로 루틴과 잇고 AI가 빠뜨린 루틴과 일정을 채운다`() {
        routines += routine(1, "빨래", nextDueAt = at(18))
        routines += routine(2, "빨래", nextDueAt = at(8))
        routines += routine(3, "화분 물주기")
        events += event(5, "병원")
        onAiCall = { response(aiItem("빨래", AiBriefingItem.Kind.CHORE), aiItem("화분물주기", AiBriefingItem.Kind.OUTING)) }

        service.getTodayBriefing(MEMBER_ID)

        assertEquals(2L, stored.single { it.kind == BriefingItemKind.CHORE }.sourceId)
        assertNull(stored.single { it.kind == BriefingItemKind.OUTING }.sourceId)
        assertEquals(setOf(1L, 3L), stored.filter { it.sourceType == BriefingSourceType.ROUTINE }.map { it.sourceId }.toSet())
        assertEquals(listOf(5L), stored.filter { it.sourceType == BriefingSourceType.CALENDAR }.map { it.sourceId })
    }

    @Test
    fun `루틴 항목을 두 번 수락해도 루틴은 한 번만 완료한다`() {
        routines += routine(1, "빨래")
        onAiCall = { response(aiItem("빨래", AiBriefingItem.Kind.CHORE)) }
        val id = service.getTodayBriefing(MEMBER_ID).single().id

        repeat(2) { assertEquals(BriefingStatus.ACCEPTED, service.accept(MEMBER_ID, id).status) }

        assertEquals(listOf(1L), completed)
        assertEquals(listOf(BriefingStatus.ACCEPTED), service.getTodayBriefing(MEMBER_ID).map { it.status })
    }

    @Test
    fun `루틴 탭에서 오늘 완료한 항목을 수락하면 완료 기록을 또 남기지 않는다`() {
        routines += routine(1, "빨래", lastCompletedAt = at(8), nextDueAt = at(8, day = 20))
        stored += item("빨래", BriefingSourceType.ROUTINE, sourceId = 1, id = 9)

        service.accept(MEMBER_ID, 9)

        assertEquals(emptyList(), completed)
    }

    @Test
    fun `삭제된 루틴의 항목과 루틴이 아닌 항목도 수락할 수 있다`() {
        stored += item("빨래", BriefingSourceType.ROUTINE, sourceId = 1, id = 9)
        stored += item("병원", BriefingSourceType.CALENDAR, sourceId = 1, id = 10)

        assertEquals(BriefingStatus.ACCEPTED, service.accept(MEMBER_ID, 9).status)
        assertEquals(BriefingStatus.ACCEPTED, service.accept(MEMBER_ID, 10).status)
        assertEquals(emptyList(), completed)
    }

    @Test
    fun `날씨만 있는 브리핑을 만든 뒤 일정과 루틴을 추가하면 AI를 다시 부르지 않고 넣는다`() {
        failAi()
        assertEquals(listOf("오늘 날씨"), titles())

        events += event(5, "병원")
        routines += routine(1, "빨래")

        repeat(2) { assertEquals(setOf("오늘 날씨", "병원", "빨래"), titles().toSet()) }
        assertEquals(3, stored.size)
        assertEquals(1, calls.count { it.first == "ai" })
    }

    @Test
    fun `내일 0시에 시작하는 일정은 오늘 할 일에 넣지 않는다`() {
        events += event(5, "내일 종일 일정", startAt = at(0, day = 11), endAt = at(0, day = 12))

        assertEquals(listOf("우산 챙기기"), titles())
    }

    @Test
    fun `삭제한 일정과 미룬 루틴의 항목은 지우고 오늘 완료한 루틴의 항목은 완료로 바꾼다`() {
        routines += routine(1, "빨래")
        routines += routine(2, "청소")
        routines += routine(3, "분리수거")
        events += event(5, "병원")
        failAi()
        weather = null
        service.getTodayBriefing(MEMBER_ID)

        routines[0] = routines[0].copy(nextDueAt = at(9, day = 12))
        routines[1] = routines[1].copy(lastCompletedAt = at(9), nextDueAt = at(9, day = 17))
        routines.removeAt(2)
        events.clear()

        assertEquals(listOf("청소" to BriefingStatus.ACCEPTED), service.getTodayBriefing(MEMBER_ID).map { it.title to it.status })
    }

    @Test
    fun `완료한 일정은 항목에서 빼고 완료를 취소하면 다시 넣는다`() {
        events += event(5, "병원")
        failAi()
        weather = null
        assertEquals(listOf("병원"), titles())

        events[0] = events[0].copy(completedAt = at(9))
        assertEquals(emptyList(), titles())

        events[0] = events[0].copy(completedAt = null)
        assertEquals(listOf("병원"), titles())
    }

    @Test
    fun `항목이 모두 지워져도 그날은 AI를 다시 부르지 않는다`() {
        weather = null
        events += event(5, "병원")
        failAi()
        service.getTodayBriefing(MEMBER_ID)
        events.clear()

        repeat(2) { assertEquals(emptyList(), titles()) }

        assertEquals(1, calls.count { it.first == "ai" })
    }

    @Test
    fun `완료·제외·수정한 항목은 원본이 사라져도 상태와 메모를 지킨다`() {
        val touched =
            listOf(
                item("빨래", BriefingSourceType.ROUTINE, sourceId = 1, id = 1, status = BriefingStatus.ACCEPTED),
                item("병원", BriefingSourceType.CALENDAR, sourceId = 5, id = 2, status = BriefingStatus.EXCLUDED),
                item("청소", BriefingSourceType.ROUTINE, sourceId = 2, id = 3, status = BriefingStatus.MODIFIED, note = "거실만"),
            )
        stored += touched

        val result = service.getTodayBriefing(MEMBER_ID)

        assertEquals(touched.map { Triple(it.id, it.status, it.note) }, result.map { Triple(it.id, it.status, it.note) })
    }

    @Test
    fun `제외한 루틴과 일정은 원본이 남아 있어도 다시 넣지 않는다`() {
        routines += routine(1, "빨래")
        events += event(5, "병원")
        stored += item("빨래", BriefingSourceType.AI, sourceId = 1, status = BriefingStatus.EXCLUDED, kind = BriefingItemKind.CHORE)
        stored += item("병원", BriefingSourceType.CALENDAR, sourceId = 5, status = BriefingStatus.EXCLUDED)

        assertEquals(2, service.getTodayBriefing(MEMBER_ID).size)
    }

    @Test
    fun `일정 제목을 바꾸면 메모한 항목도 제목만 바뀐다`() {
        events += event(5, "치과")
        stored += item("병원", BriefingSourceType.CALENDAR, sourceId = 5, status = BriefingStatus.MODIFIED, note = "보험증")

        val result = service.getTodayBriefing(MEMBER_ID).single()

        assertEquals(listOf("치과", "오늘 일정이 있어요: 치과", "보험증"), listOf(result.title, result.reason, result.note))
        assertEquals(BriefingStatus.MODIFIED, result.status)
    }

    @Test
    fun `일정 충돌 항목은 두 일정이 더 겹치지 않으면 지운다`() {
        events += event(5, "치과", startAt = at(10), endAt = at(11))
        events += event(6, "상담", startAt = at(10), endAt = at(12))
        onAiCall = { response(aiItem("'치과', '상담' 시간 조정", AiBriefingItem.Kind.CONFLICT)) }
        assertEquals(3, titles().size)

        events[1] = event(6, "상담", startAt = at(11), endAt = at(12))

        assertEquals(setOf("치과", "상담"), titles().toSet())
    }

    @Test
    fun `AI 요약을 저장해 두고 AI가 쓴 문구로 내려준다`() {
        assertEquals(BriefingSummaryResDto("AI 요약", aiGenerated = true), service.getTodaySummary(MEMBER_ID))
        assertEquals(BriefingSummaryResDto("AI 요약", aiGenerated = true), service.getTodaySummary(MEMBER_ID))
        assertEquals(1, calls.count { it.first == "ai" })
    }

    @Test
    fun `할 일을 끝내면 AI 요약 대신 남은 할 일로 만든 문구를 준다`() {
        routines += routine(1, "빨래")
        routines += routine(2, "청소")
        onAiCall = { response(aiItem("빨래", AiBriefingItem.Kind.CHORE), aiItem("청소", AiBriefingItem.Kind.CHORE)) }
        val ids = service.getTodayBriefing(MEMBER_ID).associate { it.title to it.id }

        service.accept(MEMBER_ID, ids.getValue("빨래"))
        assertEquals(
            BriefingSummaryResDto("오늘은 청소 챙기면 돼요. 천천히 해도 괜찮아요.", aiGenerated = false),
            service.getTodaySummary(MEMBER_ID),
        )

        service.accept(MEMBER_ID, ids.getValue("청소"))
        assertEquals(BriefingSummaryResDto("오늘 할 일을 모두 마쳤어요.", aiGenerated = false), service.getTodaySummary(MEMBER_ID))
    }

    @Test
    fun `일정이 바뀌거나 끝나면 AI 요약을 쓰지 않는다`() {
        events += event(5, "병원", startAt = at(10), endAt = at(11))
        assertTrue(service.getTodaySummary(MEMBER_ID).aiGenerated)

        events[0] = event(5, "병원", startAt = at(14), endAt = at(15))
        assertFalse(service.getTodaySummary(MEMBER_ID).aiGenerated)

        events[0] = event(5, "병원", startAt = at(10), endAt = at(11))
        assertTrue(service.getTodaySummary(MEMBER_ID).aiGenerated)
        now = at(12)
        assertEquals(
            BriefingSummaryResDto("오늘은 우산 챙기기 챙기면 돼요. 천천히 해도 괜찮아요.", aiGenerated = false),
            service.getTodaySummary(MEMBER_ID),
        )
    }

    @Test
    fun `메모한 항목이라도 이미 끝낸 루틴은 요약에서 말하지 않는다`() {
        routines += routine(1, "빨래", lastCompletedAt = at(8), nextDueAt = at(8, day = 17))
        stored += item("빨래", BriefingSourceType.ROUTINE, sourceId = 1, status = BriefingStatus.MODIFIED, note = "흰옷만")
        weather = null

        assertEquals(BriefingSummaryResDto(null, aiGenerated = false), service.getTodaySummary(MEMBER_ID))
    }

    @Test
    fun `언어나 말투를 바꾸면 그 언어와 말투의 기본 문구를 준다`() {
        assertTrue(service.getTodaySummary(MEMBER_ID).aiGenerated)

        style = AiStyle.PRACTICAL
        assertEquals(BriefingSummaryResDto("오늘 할 일: 우산 챙기기", aiGenerated = false), service.getTodaySummary(MEMBER_ID))
        language = MemberLanguage.EN
        assertEquals(BriefingSummaryResDto("To do today: 우산 챙기기", aiGenerated = false), service.getTodaySummary(MEMBER_ID))
    }

    @Test
    fun `AI가 실패하고 날씨만 있으면 날씨 문구를 준다`() {
        failAi()

        assertEquals(BriefingSummaryResDto("오늘 날씨: 비, 4.0°C", aiGenerated = false), service.getTodaySummary(MEMBER_ID))
    }

    @Test
    fun `AI가 항목 없이 요약만 줘도 요약을 쓴다`() {
        onAiCall = { response() }

        assertEquals(BriefingSummaryResDto("AI 요약", aiGenerated = true), service.getTodaySummary(MEMBER_ID))
        assertEquals(listOf("오늘 날씨"), titles())
    }

    @Test
    fun `할 일과 일정과 날씨가 모두 없으면 요약은 비어 있고 아무것도 저장하지 않는다`() {
        weather = null

        assertEquals(BriefingSummaryResDto(null, aiGenerated = false), service.getTodaySummary(MEMBER_ID))
        assertEquals(0, calls.count { it.first == "ai" })
        assertEquals(0, records.size)
    }

    private fun titles() = service.getTodayBriefing(MEMBER_ID).map { it.title }

    private fun failAi() {
        onAiCall = { throw ExpectedException("AI 오류", HttpStatus.SERVICE_UNAVAILABLE) }
    }

    private fun response(vararg items: AiBriefingItem) = BriefingResponse(summary = "AI 요약", items = items.toList())

    private fun aiItem(
        title: String,
        kind: AiBriefingItem.Kind = AiBriefingItem.Kind.OUTING,
    ) = AiBriefingItem(
        id = title,
        kind = kind,
        title = title,
        reason = "이유",
        priority = AiBriefingItem.Priority._1,
        source = AiBriefingItem.Source.AI,
    )

    private fun routine(
        id: Long,
        name: String,
        lastCompletedAt: Instant? = at(9, day = 3),
        nextDueAt: Instant = at(8),
    ) = RoutineResDto(
        id = id,
        name = name,
        category = RoutineCategory.LAUNDRY,
        cycleDays = 7,
        source = CycleSource.OBSERVED,
        lastCompletedAt = lastCompletedAt,
        nextDueAt = nextDueAt,
        createdAt = at(9, day = 1),
    )

    private fun event(
        id: Long,
        title: String,
        startAt: Instant = at(14),
        endAt: Instant = at(15),
    ) = CalendarEventResDto(id = id, title = title, startAt = startAt, endAt = endAt)

    private fun item(
        title: String,
        sourceType: BriefingSourceType = BriefingSourceType.AI,
        sourceId: Long? = null,
        id: Long = nextItemId++,
        status: BriefingStatus = BriefingStatus.PENDING,
        note: String? = null,
        kind: BriefingItemKind? = null,
    ) = BriefingItem(
        memberId = MEMBER_ID,
        briefingDate = TODAY,
        sourceType = sourceType,
        sourceId = sourceId,
        title = title,
        reason = "이유",
        priority = BriefingPriority.HIGH,
        status = status,
        note = note,
        kind = kind,
        id = id,
    )

    private fun BriefingItem.withId(id: Long) =
        BriefingItem(
            memberId = memberId,
            briefingDate = briefingDate,
            sourceType = sourceType,
            sourceId = sourceId,
            title = title,
            reason = reason,
            priority = priority,
            kind = kind,
            id = id,
        )

    private companion object {
        const val MEMBER_ID = 1L
        val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
        val TODAY: LocalDate = LocalDate.of(2026, 12, 10)

        fun at(
            hour: Int,
            day: Int = 10,
        ): Instant =
            TODAY
                .withDayOfMonth(day)
                .atTime(hour, 0)
                .atZone(ZONE)
                .toInstant()
    }
}
