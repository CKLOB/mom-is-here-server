package com.cklob.momishere.domain.routine

import java.time.Duration
import java.time.Instant

/** pattern 도메인(LIV-01)에서 이 루틴의 주기·완료 이력을 식별하는 키의 접두사. */
const val ROUTINE_ACTIVITY_KEY_PREFIX = "ROUTINE:"

/** pattern 도메인(LIV-01)에서 이 루틴의 주기·완료 이력을 식별하는 키. */
fun activityKeyFor(routineTaskId: Long): String = "$ROUTINE_ACTIVITY_KEY_PREFIX$routineTaskId"

/** 앱은 루틴을 만든 직후 '마지막으로 한 날'을 완료로 보낸다. 앱이 오늘 했는지 볼 때 쓰는 값과 같다. */
private val CREATION_BASELINE: Duration = Duration.ofSeconds(15)

/** '마지막으로 한 날'로 적은 완료는 실제 완료 시각이 아니므로 요일·시간대와 주간 요약에서 뺀다. */
fun RoutineTask.isActualCompletion(completedAt: Instant): Boolean = completedAt > createdAt.plus(CREATION_BASELINE)
