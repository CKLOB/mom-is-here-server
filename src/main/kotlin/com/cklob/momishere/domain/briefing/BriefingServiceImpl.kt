package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.TodayResDto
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
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Service
@Transactional(readOnly = true)
class BriefingServiceImpl(
    private val briefingItemRepository: BriefingItemRepository,
    private val routineService: RoutineService,
    private val calendarService: CalendarService,
    private val aiStyleService: AiStyleService,
    private val memberService: MemberService,
    private val aiServiceClient: AiServiceClient,
) : BriefingService {
    private val log = LoggerFactory.getLogger(javaClass)

    // 하루에 한 번만 만들 수도 있는 쓰기라 클래스 기본값(readOnly)을 덮어 읽기+쓰기 트랜잭션으로 연다.
    @Transactional
    override fun getTodayBriefing(memberId: Long): List<BriefingItemResDto> {
        val today = LocalDate.now(ZoneId.systemDefault())
        val existing = briefingItemRepository.findAllByMemberIdAndBriefingDate(memberId, today)
        val items = existing.ifEmpty { generateBriefing(memberId, today) }
        return items.sortedBy { it.priority }.map { it.toResDto() }
    }

    @Transactional
    override fun accept(
        memberId: Long,
        itemId: Long,
    ): BriefingItemResDto = updateItem(memberId, itemId) { it.status = BriefingStatus.ACCEPTED }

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

    private fun generateBriefing(
        memberId: Long,
        today: LocalDate,
    ): List<BriefingItem> {
        val now = Instant.now()
        val endOfToday = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()

        val dueRoutines =
            routineService.listRoutines(memberId).filter { routine ->
                val nextDueAt = routine.nextDueAt
                nextDueAt != null && !nextDueAt.isAfter(endOfToday)
            }
        val todaySnapshot = calendarService.getToday(memberId)
        val language = memberService.findLanguage(memberId)

        // AI 서비스가 실패하거나 항목이 없으면 규칙 결과를 쓴다. 정해진 시각의 브리핑이 빠지면 안 된다 (ADR 0015 §3).
        // ponytail: 트랜잭션 안에서 부른다. AI 응답 지연이 잦으면 호출을 트랜잭션 밖으로 뺀다.
        val items =
            generateWithAi(memberId, today, dueRoutines, todaySnapshot, language)
                ?: generateByRule(memberId, today, now, dueRoutines, todaySnapshot, language)
        return briefingItemRepository.saveAll(items)
    }

    private fun generateWithAi(
        memberId: Long,
        today: LocalDate,
        dueRoutines: List<RoutineResDto>,
        todaySnapshot: TodayResDto,
        language: MemberLanguage,
    ): List<BriefingItem>? {
        if (dueRoutines.isEmpty() && todaySnapshot.events.isEmpty() && todaySnapshot.weather == null) return null
        val zone = ZoneId.systemDefault()
        val request =
            BriefingRequest(
                date = today,
                style = aiStyleService.get(GetAiStyleReqDto(memberId)).style.toBriefingStyle(),
                events =
                    if (todaySnapshot.calendarIntegrated) {
                        todaySnapshot.events.map {
                            CalendarEvent(
                                title = it.title,
                                start = it.startAt.atZone(zone).toOffsetDateTime(),
                                end = it.endAt.atZone(zone).toOffsetDateTime(),
                            )
                        }
                    } else {
                        null
                    },
                weather = todaySnapshot.weather?.toAiWeather(),
                tasks = dueRoutines.map { PendingTask(taskType = it.name, nextDueOn = it.nextDueAt?.atZone(zone)?.toLocalDate()) },
            )
        val response =
            try {
                aiServiceClient.call(memberId, AI_READ_TIMEOUT) {
                    it
                        .post()
                        .uri("/v1/briefings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(withLanguage(request, language))
                        .retrieve()
                        .body(BriefingResponse::class.java)
                }
            } catch (e: Exception) {
                log.warn("AI briefing failed, using rule result memberId={}", memberId, e)
                return null
            } ?: return null
        if (response.items.isEmpty()) return null
        return response.items.map {
            BriefingItem(
                memberId = memberId,
                briefingDate = today,
                sourceType = BriefingSourceType.AI,
                sourceId = null,
                title = it.title.take(TITLE_MAX),
                reason = it.reason.take(REASON_MAX),
                priority = it.toBriefingPriority(),
            )
        }
    }

    private fun generateByRule(
        memberId: Long,
        today: LocalDate,
        now: Instant,
        dueRoutines: List<RoutineResDto>,
        todaySnapshot: TodayResDto,
        language: MemberLanguage,
    ): List<BriefingItem> {
        val routineItems =
            dueRoutines.map { routine ->
                val nextDueAt = requireNotNull(routine.nextDueAt)
                BriefingItem(
                    memberId = memberId,
                    briefingDate = today,
                    sourceType = BriefingSourceType.ROUTINE,
                    sourceId = routine.id,
                    title = routine.name,
                    reason = routineReason(routine.name, nextDueAt, now, language),
                    priority = routinePriority(nextDueAt, now),
                )
            }

        val calendarItems =
            todaySnapshot.events.map { event ->
                BriefingItem(
                    memberId = memberId,
                    briefingDate = today,
                    sourceType = BriefingSourceType.CALENDAR,
                    sourceId = event.id,
                    title = event.title,
                    reason = calendarReason(event.title, language),
                    priority = BriefingPriority.MEDIUM,
                )
            }

        val weatherItems =
            todaySnapshot.weather?.let { forecast ->
                listOf(
                    BriefingItem(
                        memberId = memberId,
                        briefingDate = today,
                        sourceType = BriefingSourceType.WEATHER,
                        sourceId = null,
                        title = todayWeatherTitle(language),
                        reason = weatherReason(forecast, language),
                        priority = BriefingPriority.LOW,
                    ),
                )
            } ?: emptyList()

        return routineItems + calendarItems + weatherItems
    }

    private fun updateItem(
        memberId: Long,
        itemId: Long,
        mutate: (BriefingItem) -> Unit,
    ): BriefingItemResDto {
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

    private companion object {
        // briefing_item 열 길이
        const val TITLE_MAX = 100
        const val REASON_MAX = 300

        // 응답이 늦으면 기다리지 않고 규칙 결과로 대체한다.
        val AI_READ_TIMEOUT: Duration = Duration.ofSeconds(10)
    }
}
