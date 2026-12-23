package com.cklob.momishere.domain.lifepattern

import com.cklob.momishere.domain.routine.RoutineCount
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotNull
import java.time.DayOfWeek
import java.time.LocalDate

data class UpdateLifePatternSettingReqDto(
    @Schema(description = "생활 패턴을 분석할지입니다. 끄면 미룬 기록을 지웁니다.")
    @field:NotNull(message = "enabled는 필수입니다.")
    val enabled: Boolean?,
)

data class AcceptBusyDayReqDto(
    @Schema(description = "회원이 본 바쁜 날 제안의 routineId입니다. 그 사이 제안이 바뀌었으면 409로 응답합니다.")
    @field:NotNull(message = "routineId는 필수입니다.")
    val routineId: Long?,
)

data class AnswerRepurchaseReqDto(
    @Schema(description = "회원이 본 다시 살 때 제안의 purchaseId입니다.")
    @field:NotNull(message = "purchaseId는 필수입니다.")
    val purchaseId: Long?,
)

enum class AnalysisStatus {
    READY,

    /** 기록이 모자라 아직 판단하지 않았다. */
    NOT_ENOUGH_RECORDS,

    /** 기록은 충분하지만 뚜렷한 패턴이 없다. */
    NO_CLEAR_PATTERN,
}

/** 6시간 단위로 나눈 시간대. */
enum class TimeOfDay {
    DAWN,
    MORNING,
    AFTERNOON,
    EVENING,
}

enum class LifeSuggestionType {
    /** 내일 일정이 많아 내일 할 일을 오늘 하자는 제안 */
    BUSY_DAY,

    /** 완료 기록으로 계산한 주기로 바꾸자는 제안 */
    CYCLE,

    /** 자주 미루는 일의 주기를 늘리자는 제안 */
    POSTPONE,

    /** 구매 간격으로 보아 다시 살 때가 된 물품을 장보기에 담자는 제안 */
    REPURCHASE,
}

data class LifePatternResDto(
    @Schema(description = "분석을 켰는지입니다. false면 나머지는 비어 있습니다.")
    val enabled: Boolean,
    @Schema(description = "캘린더 연동과 동의가 모두 있어 일정도 분석했는지입니다.")
    val calendarIntegrated: Boolean = false,
    val weekly: WeeklySummaryResDto? = null,
    val routines: List<RoutineAnalysisResDto> = emptyList(),
    @Schema(description = "내일 일정입니다. calendarIntegrated가 false면 null입니다.")
    val busyDay: BusyDayResDto? = null,
    @Schema(description = "지금 보여 줄 제안 하나입니다. 없으면 null입니다.")
    val suggestion: LifeSuggestionResDto? = null,
)

data class WeeklySummaryResDto(
    @Schema(description = "READY 또는 NOT_ENOUGH_RECORDS(이번 주 완료 기록 없음)입니다.")
    val status: AnalysisStatus,
    @Schema(description = "월요일부터 지금까지 완료한 횟수입니다.")
    val count: Int,
    @Schema(description = "지난주 월요일부터 같은 요일·시각까지 완료한 횟수입니다.")
    val lastWeekCount: Int,
    @Schema(description = "이번 주에 완료한 루틴별 횟수입니다. 많이 한 순서입니다.")
    val routines: List<RoutineCount>,
    val message: String,
)

data class RoutineAnalysisResDto(
    val routineId: Long,
    val name: String,
    val habit: HabitResDto,
    val postponement: PostponementResDto,
)

data class HabitResDto(
    val status: AnalysisStatus,
    @Schema(description = "분석에 쓴 완료 기록 수입니다. 같은 날 완료는 한 번으로 봅니다.")
    val recordCount: Int,
    @Schema(description = "분석에 필요한 최소 기록 수입니다.")
    val requiredCount: Int,
    @Schema(description = "주로 하는 요일입니다. 뚜렷하지 않으면 null입니다.")
    val weekday: DayOfWeek? = null,
    @Schema(description = "주로 하는 시간대입니다. DAWN 0~6시, MORNING 6~12시, AFTERNOON 12~18시, EVENING 18~24시. 뚜렷하지 않으면 null입니다.")
    val timeOfDay: TimeOfDay? = null,
    @Schema(description = "recordCount 중 이 요일·시간대에 한 횟수입니다.")
    val matchCount: Int? = null,
    val message: String? = null,
)

data class PostponementResDto(
    @Schema(description = "READY면 자주 미루는 일입니다.")
    val status: AnalysisStatus,
    @Schema(description = "미룬 날 수입니다.")
    val postponeCount: Int,
    @Schema(description = "같은 기간에 완료한 날 수입니다.")
    val completionCount: Int,
    @Schema(description = "분석에 필요한 최소 기록 수(미룬 날 + 완료한 날)입니다.")
    val requiredCount: Int,
    val message: String? = null,
)

data class BusyDayResDto(
    val date: LocalDate,
    @Schema(description = "그날 시작하는 일정 수입니다. 종일 일정은 뺍니다.")
    val eventCount: Int,
    val busy: Boolean,
)

data class LifeSuggestionResDto(
    val type: LifeSuggestionType,
    @Schema(description = "제안한 루틴입니다. REPURCHASE면 null입니다.")
    val routineId: Long? = null,
    @Schema(description = "REPURCHASE면 null입니다.")
    val routineName: String? = null,
    @Schema(description = "제안 문구입니다.")
    val message: String,
    @Schema(description = "제안한 이유입니다.")
    val reason: String,
    @Schema(description = "근거로 쓴 기록 수입니다. BUSY_DAY는 내일 일정 수, CYCLE은 완료 횟수, POSTPONE은 미룬 날 수, REPURCHASE는 산 날 수입니다.")
    val recordCount: Int,
    @Schema(description = "CYCLE과 POSTPONE에만 있습니다.")
    val currentCycleDays: Int? = null,
    @Schema(description = "주기 제안을 수락할 때 cycleDays로 그대로 보냅니다. CYCLE과 POSTPONE에만 있습니다.")
    val suggestedCycleDays: Int? = null,
    @Schema(description = "제안에 답할 때 그대로 보냅니다. REPURCHASE에만 있습니다.")
    val purchaseId: Long? = null,
    @Schema(description = "다시 살 물품 이름입니다. REPURCHASE에만 있습니다.")
    val itemName: String? = null,
)
