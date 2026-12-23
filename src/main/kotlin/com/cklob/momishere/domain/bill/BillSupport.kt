package com.cklob.momishere.domain.bill

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** 그 달의 납부일. 31일처럼 없는 날이면 마지막 날이다. */
fun dueDateIn(
    month: YearMonth,
    dayOfMonth: Int,
): LocalDate = month.atDay(minOf(dayOfMonth, month.lengthOfMonth()))

/** 오늘부터 가장 가까운, 아직 내지 않은 납부일. */
fun nextDueOn(
    dayOfMonth: Int,
    today: LocalDate,
    paidThrough: LocalDate?,
): LocalDate =
    generateSequence(YearMonth.from(today)) { it.plusMonths(1) }
        .map { dueDateIn(it, dayOfMonth) }
        .first { !it.isBefore(today) && (paidThrough == null || it.isAfter(paidThrough)) }

/** 당일과 정한 날수 전, 두 번만 알린다. */
fun isBillReminderDay(
    bill: BillResDto,
    today: LocalDate,
): Boolean = ChronoUnit.DAYS.between(today, bill.nextDueOn).let { it == 0L || it == bill.remindDaysBefore.toLong() }
