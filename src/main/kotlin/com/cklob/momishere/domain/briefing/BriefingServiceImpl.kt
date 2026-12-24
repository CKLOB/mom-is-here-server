package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.BriefingRequest
import com.cklob.momishere.global.ai.client.models.BriefingResponse
import com.cklob.momishere.global.ai.client.models.CalendarEvent
import com.cklob.momishere.global.ai.client.models.PendingTask
import com.cklob.momishere.global.ai.withLanguage
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import com.cklob.momishere.global.ai.client.models.BriefingItem as AiBriefingItem

@Service
@Transactional(readOnly = true)
class BriefingServiceImpl(
    private val briefingItemRepository: BriefingItemRepository,
    private val briefingSummaryRepository: BriefingSummaryRepository,
    private val routineService: RoutineService,
    private val calendarService: CalendarService,
    private val aiStyleService: AiStyleService,
    private val memberService: MemberService,
    private val aiServiceClient: AiServiceClient,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock = Clock.systemDefaultZone(),
) : BriefingService {
    private val log = LoggerFactory.getLogger(javaClass)

    // 앱이 브리핑과 요약을 함께 조회해도 하루치를 한 번만 만든다.
    private val generating = ConcurrentHashMap<Pair<Long, LocalDate>, CompletableFuture<BriefingDraft?>>()

    // 날씨·AI 호출을 기다리는 동안 DB 커넥션을 잡지 않도록 트랜잭션 밖에서 만들고, 저장·갱신만 트랜잭션으로 묶는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun getTodayBriefing(memberId: Long): List<BriefingItemResDto> =
        refreshToday(memberId)
            ?.items
            .orEmpty()
            .map { it.toResDto() }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun getTodaySummary(memberId: Long): BriefingSummaryResDto {
        val briefing = refreshToday(memberId) ?: return BriefingSummaryResDto(summary = null, aiGenerated = false)
        briefing.validAiSummary()?.let { return BriefingSummaryResDto(summary = it, aiGenerated = true) }
        val language = briefing.source.language
        val summary =
            defaultSummary(briefing.remainingTitles(), briefing.source.style, language)
                ?: allDoneSummary(language).takeIf { briefing.hasDoneItem() }
                ?: calendarService.getToday(memberId).weather?.let { weatherReason(it, language) }
        return BriefingSummaryResDto(summary = summary, aiGenerated = false)
    }

    @Transactional
    override fun accept(
        memberId: Long,
        itemId: Long,
    ): BriefingItemResDto =
        updateItem(memberId, itemId) {
            if (it.status != BriefingStatus.ACCEPTED) completeRoutineOf(it)
            it.status = BriefingStatus.ACCEPTED
        }

    @Transactional
    override fun exclude(
        memberId: Long,
        itemId: Long,
    ): BriefingItemResDto = updateItem(memberId, itemId) { it.status = BriefingStatus.EXCLUDED }

    @Transactional
    override fun modify(
        memberId: Long,
        itemId: Long,
        note: String,
    ): BriefingItemResDto =
        updateItem(memberId, itemId) {
            it.status = BriefingStatus.MODIFIED
            it.note = note
        }

    /** 오늘치가 없으면 만들고, 있으면 지금 일정·루틴에 맞춘다. 만들 재료가 하나도 없으면 null이다. */
    private fun refreshToday(memberId: Long): TodayBriefing? {
        val today = LocalDate.now(clock)
        return syncToday(memberId, today, draft = null)
            ?: generateOnce(memberId, today)?.let { syncToday(memberId, today, it) }
    }

    /**
     * 저장된 하루치를 지금 일정·루틴에 맞춘다. 저장된 것이 없으면 [draft]를 저장하고, [draft]도 없으면 null이다.
     * 회원 단위로 줄을 세우고 잠근 뒤에 일정·루틴을 읽어, 하루치가 두 번 저장되거나 오래된 목록으로 되돌아가지 않는다.
     */
    private fun syncToday(
        memberId: Long,
        today: LocalDate,
        draft: BriefingDraft?,
    ): TodayBriefing? =
        transactionTemplate.execute {
            briefingItemRepository.lockByMemberId(memberId)
            var record = briefingSummaryRepository.findByMemberIdAndBriefingDate(memberId, today)
            var saved = briefingItemRepository.findAllByMemberIdAndBriefingDate(memberId, today)
            if (record == null && saved.isEmpty()) {
                if (draft == null) return@execute null
                record = briefingSummaryRepository.save(draft.record)
                saved = briefingItemRepository.saveAll(draft.items)
            }
            val source = loadSource(memberId, today, calendarService.getTodayEvents(memberId).orEmpty())
            val items = syncItems(memberId, saved, source).sortedWith(compareBy({ it.priority }, { it.id }))
            TodayBriefing(items = items, record = record, source = source)
        }

    /** 사용자가 손대지 않은(PENDING) 항목만 정리한다. 완료·제외·수정한 항목의 상태와 메모는 그대로 둔다. */
    private fun syncItems(
        memberId: Long,
        saved: List<BriefingItem>,
        source: BriefingSource,
    ): List<BriefingItem> {
        val (stale, kept) =
            saved.partition { item ->
                if (item.status != BriefingStatus.PENDING || source.isCurrent(item)) return@partition false
                val doneToday = source.routines.any { it.id == item.routineId && source.isDoneToday(it) }
                if (doneToday) {
                    item.status = BriefingStatus.ACCEPTED
                    item.updatedAt = source.now
                }
                !doneToday
            }
        if (stale.isNotEmpty()) briefingItemRepository.deleteAll(stale)
        kept
            .filter { it.status == BriefingStatus.PENDING || it.status == BriefingStatus.MODIFIED }
            .forEach { source.refresh(it) }

        val routineIds = kept.mapNotNull { it.routineId }.toSet()
        val eventIds = kept.filter { it.sourceType == BriefingSourceType.CALENDAR }.map { it.sourceId }.toSet()
        val added =
            source.dueRoutines.filter { it.id !in routineIds }.map { routineItem(memberId, it, source) } +
                source.events.filter { it.id !in eventIds }.map { calendarItem(memberId, it, source) }
        return if (added.isEmpty()) kept else kept + briefingItemRepository.saveAll(added)
    }

    /** 같은 회원의 하루치를 이미 만들고 있으면 새로 만들지 않고 그 결과를 기다린다. */
    private fun generateOnce(
        memberId: Long,
        today: LocalDate,
    ): BriefingDraft? {
        val key = memberId to today
        val mine = CompletableFuture<BriefingDraft?>()
        generating.putIfAbsent(key, mine)?.let { return it.join() }
        return try {
            generateBriefing(memberId, today).also { mine.complete(it) }
        } catch (e: Throwable) {
            mine.completeExceptionally(e)
            throw e
        } finally {
            generating.remove(key)
        }
    }

    private fun generateBriefing(
        memberId: Long,
        today: LocalDate,
    ): BriefingDraft? {
        val snapshot = calendarService.getToday(memberId)
        // snapshot의 일정은 회원에게 보여 줄 것이라 AI에 보내면 안 되는 것도 있다. 날씨를 기다린 뒤에 읽어 그사이 철회한 동의를 따른다.
        val aiEvents = calendarService.getTodayEvents(memberId)
        val source = loadSource(memberId, today, aiEvents.orEmpty())
        if (source.dueRoutines.isEmpty() && source.events.isEmpty() && snapshot.weather == null) return null

        // AI 서비스가 실패하거나 항목이 없으면 규칙 결과를 쓴다. 정해진 시각의 브리핑이 빠지면 안 된다 (ADR 0015 §3).
        // 규칙 결과의 루틴·일정 항목은 저장할 때 syncItems가 채운다. AI가 일정 자체를 항목으로 주지 않아도 빠지지 않는다.
        val response = callAi(memberId, source, snapshot.weather, canSeeEvents = aiEvents != null)
        val aiItems = response?.let { toItems(memberId, it, source) }.orEmpty()
        return BriefingDraft(
            items = aiItems.ifEmpty { listOfNotNull(snapshot.weather?.let { weatherItem(memberId, it, source) }) },
            record =
                BriefingSummary(
                    memberId = memberId,
                    briefingDate = today,
                    aiSummary =
                        response
                            ?.summary
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.take(SUMMARY_MAX),
                    basis = source.basis,
                ),
        )
    }

    private fun loadSource(
        memberId: Long,
        today: LocalDate,
        events: List<CalendarEventResDto>,
    ) = BriefingSource(
        today = today,
        now = clock.instant(),
        zone = clock.zone,
        routines = routineService.listRoutines(memberId),
        todayEvents = events,
        language = memberService.findLanguage(memberId),
        style = aiStyleService.get(GetAiStyleReqDto(memberId)).style,
    )

    private fun callAi(
        memberId: Long,
        source: BriefingSource,
        weather: WeatherForecast?,
        canSeeEvents: Boolean,
    ): BriefingResponse? {
        val zone = source.zone
        val request =
            BriefingRequest(
                date = source.today,
                style = source.style.toBriefingStyle(),
                events =
                    if (canSeeEvents) {
                        source.events.map {
                            CalendarEvent(
                                title = it.title,
                                start = it.startAt.atZone(zone).toOffsetDateTime(),
                                end = it.endAt.atZone(zone).toOffsetDateTime(),
                            )
                        }
                    } else {
                        null
                    },
                weather = weather?.toAiWeather(),
                tasks = source.dueRoutines.map { PendingTask(taskType = it.name, nextDueOn = it.nextDueAt?.atZone(zone)?.toLocalDate()) },
            )
        return try {
            aiServiceClient.call(memberId, AI_READ_TIMEOUT) {
                it
                    .post()
                    .uri("/v1/briefings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(withLanguage(request, source.language))
                    .retrieve()
                    .body(BriefingResponse::class.java)
            }
        } catch (e: Exception) {
            log.warn("AI briefing failed, using rule result memberId={}", memberId, e)
            null
        }
    }

    /** AI 응답에는 루틴 id가 없다. 집안일 항목의 제목이 보낸 루틴 이름 그대로라 이름으로 원본 루틴을 찾는다. */
    private fun toItems(
        memberId: Long,
        response: BriefingResponse,
        source: BriefingSource,
    ): List<BriefingItem> {
        // 이름이 같은 루틴은 AI가 가장 급한 하나로 합치므로 예정일이 이른 것부터 잇는다.
        val unlinked = source.dueRoutines.sortedBy { it.nextDueAt }.toMutableList()
        return response.items.map { item ->
            val routine =
                unlinked
                    .find { item.kind == AiBriefingItem.Kind.CHORE && titleKey(it.name) == titleKey(item.title) }
                    ?.also { unlinked.remove(it) }
            val title = item.title.take(TITLE_MAX)
            BriefingItem(
                memberId = memberId,
                briefingDate = source.today,
                sourceType = BriefingSourceType.AI,
                sourceId = routine?.id,
                title = title,
                reason = item.reason.take(REASON_MAX),
                priority = item.toBriefingPriority(),
                // 제목으로 두 일정을 찾을 수 없는 충돌 항목은 나중에 맞춰 볼 수 없으니 종류를 비워 그대로 둔다.
                kind =
                    BriefingItemKind
                        .valueOf(item.kind.name)
                        .takeUnless { it == BriefingItemKind.CONFLICT && !hasConflict(title, source.events) },
            )
        }
    }

    private fun routineItem(
        memberId: Long,
        routine: RoutineResDto,
        source: BriefingSource,
    ): BriefingItem {
        val nextDueAt = requireNotNull(routine.nextDueAt)
        return BriefingItem(
            memberId = memberId,
            briefingDate = source.today,
            sourceType = BriefingSourceType.ROUTINE,
            sourceId = routine.id,
            title = routine.name,
            reason = routineReason(routine.name, nextDueAt, source.now, source.language),
            priority = routinePriority(nextDueAt, source.now),
        )
    }

    private fun calendarItem(
        memberId: Long,
        event: CalendarEventResDto,
        source: BriefingSource,
    ) = BriefingItem(
        memberId = memberId,
        briefingDate = source.today,
        sourceType = BriefingSourceType.CALENDAR,
        sourceId = event.id,
        title = event.title,
        reason = calendarReason(event.title, source.language),
        priority = BriefingPriority.MEDIUM,
    )

    private fun weatherItem(
        memberId: Long,
        forecast: WeatherForecast,
        source: BriefingSource,
    ) = BriefingItem(
        memberId = memberId,
        briefingDate = source.today,
        sourceType = BriefingSourceType.WEATHER,
        sourceId = null,
        title = todayWeatherTitle(source.language),
        reason = weatherReason(forecast, source.language),
        priority = BriefingPriority.LOW,
    )

    /** 지워진 루틴이면 넘어간다. 루틴 탭에서 오늘 이미 완료했으면 기록을 또 남기지 않는다. */
    private fun completeRoutineOf(item: BriefingItem) {
        val routineId = item.routineId ?: return
        val source = loadSource(item.memberId, LocalDate.now(clock), events = emptyList())
        val routine = source.routines.find { it.id == routineId } ?: return
        if (!source.isDoneToday(routine)) routineService.completeRoutine(item.memberId, routineId, source.now)
    }

    private fun updateItem(
        memberId: Long,
        itemId: Long,
        mutate: (BriefingItem) -> Unit,
    ): BriefingItemResDto {
        // 두 번 눌러도 한 번만 처리하고, 조회 중 갱신(syncToday)과 서로 덮어쓰지 않게 줄을 세운다.
        briefingItemRepository.lockByMemberId(memberId)
        val item =
            briefingItemRepository.findById(itemId).orElseThrow {
                ExpectedException("존재하지 않는 브리핑 항목입니다.", HttpStatus.NOT_FOUND)
            }
        if (item.memberId != memberId) {
            throw ExpectedException("본인의 브리핑만 바꿀 수 있습니다.", HttpStatus.FORBIDDEN)
        }
        mutate(item)
        item.updatedAt = Instant.now()
        return briefingItemRepository.save(item).toResDto()
    }

    /** 새로 만들었지만 아직 저장하지 않은 하루치. */
    private class BriefingDraft(
        val items: List<BriefingItem>,
        val record: BriefingSummary,
    )

    private companion object {
        // briefing_item, briefing_summary 열 길이
        const val TITLE_MAX = 100
        const val REASON_MAX = 300
        const val SUMMARY_MAX = 500

        // 응답이 늦으면 기다리지 않고 규칙 결과로 대체한다.
        val AI_READ_TIMEOUT: Duration = Duration.ofSeconds(10)
    }
}
