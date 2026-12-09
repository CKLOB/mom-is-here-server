package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.knowhow.KnowledgeResDto
import com.cklob.momishere.domain.routine.RoutineCategory
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant
import java.time.LocalDate

data class CreateGuideReqDto(
    @Schema(description = "생활 질문입니다. routineId와 둘 중 하나만 보냅니다.")
    @field:Size(max = 200, message = "question은 200자 이하여야 합니다.")
    val question: String? = null,
    @Schema(description = "가이드를 받을 예정 작업의 루틴 ID입니다. question과 둘 중 하나만 보냅니다.")
    val routineId: Long? = null,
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
    @Schema(description = "항목을 뽑은 근거 문서 ID입니다. 문서가 지워지면 비어 있습니다.")
    val knowledgeDocumentId: Long?,
)

data class GuideSourceResDto(
    val knowledgeDocumentId: Long,
    val title: String,
    val sourceName: String,
    val sourceUrl: String,
    val lastVerifiedAt: LocalDate,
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
    @Schema(description = "가이드의 근거 문서입니다.")
    val sources: List<GuideSourceResDto>,
    val createdAt: Instant,
)

fun LifeGuideItem.toResDto() =
    GuideItemResDto(
        id = requireNotNull(id),
        content = content,
        checked = checked,
        knowledgeDocumentId = knowledgeDocumentId,
    )

fun KnowledgeResDto.toSourceResDto() =
    GuideSourceResDto(
        knowledgeDocumentId = id,
        title = title,
        sourceName = sourceName,
        sourceUrl = sourceUrl,
        lastVerifiedAt = lastVerifiedAt,
    )

fun LifeGuide.toResDto(
    items: List<LifeGuideItem>,
    sources: List<KnowledgeResDto>,
) = GuideResDto(
    id = requireNotNull(id),
    title = title,
    routineTaskId = routineTaskId,
    supplies = items.filter { it.kind == GuideItemKind.SUPPLY }.map { it.toResDto() },
    steps = items.filter { it.kind == GuideItemKind.STEP }.map { it.toResDto() },
    sources = sources.map { it.toSourceResDto() },
    createdAt = createdAt,
)
