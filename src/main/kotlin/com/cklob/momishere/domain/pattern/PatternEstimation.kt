package com.cklob.momishere.domain.pattern

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** 추정에 쓸 최근 완료 기록 개수. 너무 오래된 변화까지 반영하지 않도록 창을 둔다. */
const val ESTIMATION_WINDOW = 12

/** 실제 주기를 계산하는 데 필요한 최소 완료 간격 수. */
const val MIN_RECORDED_GAPS = 3

/** 실제 주기 계산에 쓸 최근 완료 간격 수. 짧게 둬서 요즘 바뀐 습관을 먼저 반영한다. */
const val MAX_RECORDED_GAPS = 5

/** 간격 중앙값 대비 중앙절대편차가 이 이하이면 간격이 고르다고 본다. AI 레포 app/patterns/service.py와 같은 값이다. */
const val MAX_REGULAR_SPREAD = 0.25

/** 지금 주기와 이 비율 이상 차이 날 때만 바꾸자고 제안한다. */
const val MIN_SUGGESTION_DIFF_RATIO = 0.2

/** 완료 시각들의 연속 간격을 평균 내 주기(일)를 추정한다. 간격이 없으면(기록 1개 이하) null. */
fun estimateCycleDays(completedAtList: List<Instant>): Int? {
    if (completedAtList.size < 2) return null
    val sorted = completedAtList.sorted()
    val gapsInDays = sorted.zipWithNext { earlier, later -> ChronoUnit.DAYS.between(earlier, later) }
    return gapsInDays.average().roundToInt().coerceAtLeast(1)
}

data class RecordedCycle(
    val cycleDays: Int,
    val gapCount: Int,
)

/** 최근 완료 간격의 중앙값으로 실제 주기를 계산한다. 같은 날 완료는 한 번으로 보고, 간격이 모자라거나 고르지 않으면 null. */
fun calculateRecordedCycle(
    completedAtList: List<Instant>,
    zone: ZoneId,
): RecordedCycle? {
    val dates = completedAtList.map { it.atZone(zone).toLocalDate() }.distinct().sorted()
    val gaps = dates.zipWithNext { earlier, later -> ChronoUnit.DAYS.between(earlier, later).toDouble() }.takeLast(MAX_RECORDED_GAPS)
    if (gaps.size < MIN_RECORDED_GAPS) return null
    val middle = median(gaps)
    if (median(gaps.map { abs(it - middle) }) / middle > MAX_REGULAR_SPREAD) return null
    return RecordedCycle(cycleDays = middle.roundToInt(), gapCount = gaps.size)
}

/**
 * 실제 주기가 회원이 정한 주기와 다르면 바꾸자는 제안을 만든다.
 * 회원이 주기를 정하거나 제안에 답한 뒤에는 그 직전 완료부터 센 간격만 근거로 쓴다.
 */
fun suggestCycle(
    pattern: ActivityPattern,
    completedAtList: List<Instant>,
    zone: ZoneId,
): CycleSuggestionResDto? {
    val current = pattern.cycleDays?.takeIf { pattern.source == CycleSource.OBSERVED } ?: return null
    val base = pattern.cycleDecidedAt?.let { decidedAt -> completedAtList.filter { it <= decidedAt }.maxOrNull() }
    val recorded = calculateRecordedCycle(completedAtList.filter { base == null || it >= base }, zone) ?: return null
    val diff = abs(recorded.cycleDays - current)
    if (diff == 0 || diff.toDouble() / current < MIN_SUGGESTION_DIFF_RATIO) return null
    return CycleSuggestionResDto(currentCycleDays = current, suggestedCycleDays = recorded.cycleDays, intervalCount = recorded.gapCount)
}

private fun median(values: List<Double>): Double {
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
}

fun nextDueAt(
    lastCompletedAt: Instant,
    cycleDays: Int,
): Instant = lastCompletedAt.plus(cycleDays.toLong(), ChronoUnit.DAYS)
