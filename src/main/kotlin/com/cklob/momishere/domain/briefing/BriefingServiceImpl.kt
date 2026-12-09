package com.cklob.momishere.domain.briefing

import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Service
@Transactional(readOnly = true)
class BriefingServiceImpl(
    private val briefingItemRepository: BriefingItemRepository,
    private val routineService: RoutineService,
    private val calendarService: CalendarService,
) : BriefingService {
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

        val routineItems =
            routineService.listRoutines(memberId).mapNotNull { routine ->
                val nextDueAt = routine.nextDueAt
                if (nextDueAt == null || nextDueAt.isAfter(endOfToday)) return@mapNotNull null
                BriefingItem(
                    memberId = memberId,
                    briefingDate = today,
                    sourceType = BriefingSourceType.ROUTINE,
                    sourceId = routine.id,
                    title = routine.name,
                    reason = routineReason(routine.name, nextDueAt, now),
                    priority = routinePriority(nextDueAt, now),
                )
            }

        val todaySnapshot = calendarService.getToday(memberId)
        val calendarItems =
            todaySnapshot.events.map { event ->
                BriefingItem(
                    memberId = memberId,
                    briefingDate = today,
                    sourceType = BriefingSourceType.CALENDAR,
                    sourceId = event.id,
                    title = event.title,
                    reason = calendarReason(event.title),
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
                        title = "오늘 날씨",
                        reason = weatherReason(forecast),
                        priority = BriefingPriority.LOW,
                    ),
                )
            } ?: emptyList()

        return briefingItemRepository.saveAll(routineItems + calendarItems + weatherItems)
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
}
