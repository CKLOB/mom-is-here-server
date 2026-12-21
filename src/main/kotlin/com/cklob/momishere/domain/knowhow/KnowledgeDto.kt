package com.cklob.momishere.domain.knowhow

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Size
import java.time.LocalDate

data class QueryKnowledgeReqDto(
    @Schema(description = "분류입니다. 비우면 전체 분류를 찾습니다.")
    val category: KnowledgeCategory? = null,
    @Schema(description = "제목이나 본문에 들어 있는 문구입니다. 비우면 전체를 찾습니다.")
    @field:Size(max = 100, message = "키워드는 100자 이하여야 합니다.")
    val keyword: String? = null,
    @field:Min(0, message = "page는 0 이상이어야 합니다.")
    val page: Int = 0,
    @field:Min(1, message = "size는 1 이상이어야 합니다.")
    @field:Max(100, message = "size는 100 이하여야 합니다.")
    val size: Int = 20,
)

/** AI 답변의 근거 문서를 찾는 조건. 다른 도메인이 [KnowledgeService.findGrounding]으로 넘긴다. */
data class FindKnowledgeGroundingReqDto(
    val question: String,
    val category: KnowledgeCategory? = null,
    val limit: Int = 5,
) {
    init {
        require(limit in 1..20) { "limit은 1 이상 20 이하여야 합니다." }
    }
}

data class KnowledgeResDto(
    val id: Long,
    val category: KnowledgeCategory,
    val title: String,
    val body: String,
    @Schema(description = "출처 이름입니다.")
    val sourceName: String,
    @Schema(description = "출처 주소입니다.")
    val sourceUrl: String,
    @Schema(description = "출처 내용을 마지막으로 확인한 날짜입니다.")
    val lastVerifiedAt: LocalDate,
)

fun KnowledgeDocument.toResDto() =
    KnowledgeResDto(
        id = requireNotNull(id),
        category = category,
        title = title,
        body = body,
        sourceName = sourceName,
        sourceUrl = sourceUrl,
        lastVerifiedAt = lastVerifiedAt,
    )
