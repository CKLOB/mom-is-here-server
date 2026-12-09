package com.cklob.momishere.domain.pattern

import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** 추정에 쓸 최근 완료 기록 개수. 너무 오래된 변화까지 반영하지 않도록 창을 둔다. */
const val ESTIMATION_WINDOW = 12

/** 완료 시각들의 연속 간격을 평균 내 주기(일)를 추정한다. 간격이 없으면(기록 1개 이하) null. */
fun estimateCycleDays(completedAtList: List<Instant>): Int? {
    if (completedAtList.size < 2) return null
    val sorted = completedAtList.sorted()
    val gapsInDays = sorted.zipWithNext { earlier, later -> ChronoUnit.DAYS.between(earlier, later) }
    return gapsInDays.average().roundToInt().coerceAtLeast(1)
}

fun nextDueAt(
    lastCompletedAt: Instant,
    cycleDays: Int,
): Instant = lastCompletedAt.plus(cycleDays.toLong(), ChronoUnit.DAYS)
