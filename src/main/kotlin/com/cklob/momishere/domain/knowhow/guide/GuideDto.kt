package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.routine.RoutineCategory
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class CreateGuideReqDto(
    @Schema(description = "생활 질문입니다. routineId와 둘 중 하나만 보냅니다.")
    @field:Size(max = 200, message = "question은 200자 이하여야 합니다.")
    val question: String? = null,
    @Schema(description = "가이드를 받을 예정 작업의 루틴 ID입니다. question과 둘 중 하나만 보냅니다.")
    val routineId: Long? = null,
    @Schema(description = "사용자 환경입니다. 예: 원룸, 드럼 세탁기, 반려묘")
    @field:Size(max = 500, message = "environment는 500자 이하여야 합니다.")
    val environment: String? = null,
    @Schema(description = "관련 경험입니다. 예: 처음 해 봄, 지난번에 얼룩이 남음")
    @field:Size(max = 500, message = "experience는 500자 이하여야 합니다.")
    val experience: String? = null,
)

data class QueryGuideReqDto(
    @field:Min(0, message = "page는 0 이상이어야 합니다.")
    val page: Int = 0,
    @field:Min(1, message = "size는 1 이상이어야 합니다.")
    @field:Max(100, message = "size는 100 이하여야 합니다.")
    val size: Int = 20,
)

data class SetGuideItemCheckedReqDto(
    val checked: Boolean,
)

data class CreateRoutineFromGuideReqDto(
    @field:NotNull(message = "category는 필수입니다.")
    val category: RoutineCategory,
    @field:Min(1, message = "initialCycleDays는 1 이상이어야 합니다.")
    val initialCycleDays: Int,
)

data class GuideItemResDto(
    val id: Long,
    val content: String,
    @Schema(description = "체크리스트에서 완료로 표시했는지 여부입니다.")
    val checked: Boolean,
)

data class GuideSourceResDto(
    val title: String,
    @Schema(description = "지식 분류입니다. 예: 세탁, 청소")
    val category: String,
    val sourceName: String,
    val sourceUrl: String,
)

data class GuideSummaryResDto(
    val id: Long,
    val title: String,
    @Schema(description = "가이드를 받은 예정 작업이나 가이드에서 만든 작업의 루틴 ID입니다.")
    val routineTaskId: Long?,
    val createdAt: Instant,
)

data class GuideResDto(
    val id: Long,
    val title: String,
    @Schema(description = "가이드를 받은 예정 작업이나 가이드에서 만든 작업의 루틴 ID입니다.")
    val routineTaskId: Long?,
    @Schema(description = "준비물 체크리스트입니다.")
    val supplies: List<GuideItemResDto>,
    @Schema(description = "단계별 안내입니다. 순서대로 진행합니다.")
    val steps: List<GuideItemResDto>,
    @Schema(description = "마친 뒤 확인할 항목입니다.")
    val checklist: List<GuideItemResDto>,
    @Schema(description = "가이드의 근거 출처입니다.")
    val sources: List<GuideSourceResDto>,
    val createdAt: Instant,
)

fun LifeGuideItem.toResDto() =
    GuideItemResDto(
        id = requireNotNull(id),
        content = content,
        checked = checked,
    )

fun LifeGuideSource.toResDto() = GuideSourceResDto(title = title, category = category, sourceName = sourceName, sourceUrl = sourceUrl)

fun LifeGuide.toSummaryResDto() =
    GuideSummaryResDto(id = requireNotNull(id), title = title, routineTaskId = routineTaskId, createdAt = createdAt)

fun LifeGuide.toResDto(
    items: List<LifeGuideItem>,
    sources: List<LifeGuideSource>,
) = GuideResDto(
    id = requireNotNull(id),
    title = title,
    routineTaskId = routineTaskId,
    supplies = items.filter { it.kind == GuideItemKind.SUPPLY }.map { it.toResDto() },
    steps = items.filter { it.kind == GuideItemKind.STEP }.map { it.toResDto() },
    checklist = items.filter { it.kind == GuideItemKind.CHECKLIST }.map { it.toResDto() },
    sources = sources.map { it.toResDto() },
    createdAt = createdAt,
)
