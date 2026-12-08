package com.cklob.momishere.domain.routine

/** pattern 도메인(LIV-01)에서 이 루틴의 주기·완료 이력을 식별하는 키. */
fun activityKeyFor(routineTaskId: Long): String = "ROUTINE:$routineTaskId"
