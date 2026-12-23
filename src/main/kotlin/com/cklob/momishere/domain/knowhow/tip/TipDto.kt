package com.cklob.momishere.domain.knowhow.tip

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.LocalDateTime

data class CreateTipReqDto(
    @field:NotBlank(message = "제목을 입력해야 합니다.")
    @field:Size(max = 200, message = "제목은 200자 이하여야 합니다.")
    val title: String,
    @Schema(description = "본문입니다. 전화번호나 이메일 주소가 있으면 거절합니다.")
    @field:NotBlank(message = "본문을 입력해야 합니다.")
    @field:Size(max = 5000, message = "본문은 5000자 이하여야 합니다.")
    val body: String,
    @Schema(description = "출처입니다. 책 이름이나 주소 등을 적습니다. 없으면 비웁니다. 전화번호나 이메일 주소가 있으면 거절합니다.")
    @field:Size(max = 500, message = "출처는 500자 이하여야 합니다.")
    val source: String? = null,
)

/** 컨트롤러가 요청 본문에 호출자를 붙여 서비스로 넘긴다. */
data class CreateTipCommand(
    val memberId: Long,
    val reqDto: CreateTipReqDto,
)

data class UpdateTipCommand(
    val tipId: Long,
    val memberId: Long,
    val reqDto: CreateTipReqDto,
)

data class QueryTipReqDto(
    @Schema(description = "제목이나 본문에 들어 있는 문구입니다. 비우면 전체를 찾습니다.")
    @field:Size(max = 100, message = "키워드는 100자 이하여야 합니다.")
    val keyword: String? = null,
    @field:Min(0, message = "page는 0 이상이어야 합니다.")
    val page: Int = 0,
    @field:Min(1, message = "size는 1 이상이어야 합니다.")
    @field:Max(100, message = "size는 100 이하여야 합니다.")
    val size: Int = 20,
)

data class PageReqDto(
    @field:Min(0, message = "page는 0 이상이어야 합니다.")
    val page: Int = 0,
    @field:Min(1, message = "size는 1 이상이어야 합니다.")
    @field:Max(100, message = "size는 100 이하여야 합니다.")
    val size: Int = 20,
)

data class QuerySavedTipCommand(
    val memberId: Long,
    val reqDto: PageReqDto,
)

data class QueryMyTipCommand(
    val memberId: Long,
    val reqDto: PageReqDto,
)

data class TipMemberReqDto(
    val tipId: Long,
    val memberId: Long,
)

data class ReportTipReqDto(
    @field:NotBlank(message = "신고 사유를 입력해야 합니다.")
    @field:Size(max = 500, message = "신고 사유는 500자 이하여야 합니다.")
    val reason: String,
)

data class ReportTipCommand(
    val tipId: Long,
    val memberId: Long,
    val reason: String,
)

data class ReviewTipReqDto(
    val status: TipReviewStatus,
    @Schema(description = "미검증 표시입니다. 비우면 그대로 둡니다.")
    val unverified: Boolean? = null,
    @Schema(description = "숨김 사유입니다. 상태가 HIDDEN일 때만 저장하며, 다른 상태에서는 비워집니다.")
    @field:Size(max = 500, message = "숨김 사유는 500자 이하여야 합니다.")
    val hiddenReason: String? = null,
)

data class ReviewTipCommand(
    val tipId: Long,
    val reqDto: ReviewTipReqDto,
)

data class TipResDto(
    val id: Long,
    @Schema(description = "작성자 회원 ID입니다.")
    val memberId: Long,
    val title: String,
    val body: String,
    @Schema(description = "출처입니다. 없으면 null입니다.")
    val source: String?,
    @Schema(description = "검토 상태입니다. 공개 검색에는 PUBLISHED만 나옵니다.")
    val reviewStatus: TipReviewStatus,
    @Schema(description = "신뢰성이 확인되지 않은 팁이면 true입니다. 앱은 구분해서 표시합니다.")
    val unverified: Boolean,
    @Schema(description = "숨김 처리된 사유입니다. 숨김 상태가 아니거나 사유가 없으면 null입니다.")
    val hiddenReason: String? = null,
    val createdAt: LocalDateTime,
)

data class MyTipResDto(
    val id: Long,
    @Schema(description = "작성자 회원 ID입니다.")
    val memberId: Long,
    val title: String,
    val body: String,
    @Schema(description = "출처입니다. 없으면 null입니다.")
    val source: String?,
    @Schema(description = "검토 상태입니다.")
    val reviewStatus: TipReviewStatus,
    @Schema(description = "신뢰성이 확인되지 않은 팁이면 true입니다. 앱은 구분해서 표시합니다.")
    val unverified: Boolean,
    @Schema(description = "숨김 처리된 사유입니다. 숨김 상태가 아니거나 사유가 없으면 null입니다.")
    val hiddenReason: String?,
    @Schema(description = "다른 회원이 이 팁을 저장한 횟수입니다.")
    val savedCount: Long,
    val createdAt: LocalDateTime,
)

data class TipReportResDto(
    val id: Long,
    val tipId: Long,
    val reason: String,
    val createdAt: LocalDateTime,
)

fun Tip.toResDto() =
    TipResDto(
        id = requireNotNull(id),
        memberId = memberId,
        title = title,
        body = body,
        source = source,
        reviewStatus = reviewStatus,
        unverified = unverified,
        hiddenReason = hiddenReason,
        createdAt = createdAt,
    )

fun Tip.toMyResDto(savedCount: Long) =
    MyTipResDto(
        id = requireNotNull(id),
        memberId = memberId,
        title = title,
        body = body,
        source = source,
        reviewStatus = reviewStatus,
        unverified = unverified,
        hiddenReason = hiddenReason,
        savedCount = savedCount,
        createdAt = createdAt,
    )

fun TipReport.toResDto() = TipReportResDto(id = requireNotNull(id), tipId = tipId, reason = reason, createdAt = createdAt)
