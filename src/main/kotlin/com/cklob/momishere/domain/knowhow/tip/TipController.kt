package com.cklob.momishere.domain.knowhow.tip

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
import org.springframework.data.web.PagedModel
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "생활 팁 공유")
@RestController
@RequestMapping("/v1/tips")
class TipController(
    private val tipService: TipService,
) {
    @Operation(summary = "팁 게시", description = "검토 전 상태로 저장합니다. 운영자가 게시해야 공개 검색에 나옵니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun create(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @Valid @RequestBody reqDto: CreateTipReqDto,
    ): TipResDto = tipService.create(CreateTipCommand(userId, reqDto))

    @Operation(summary = "팁 검색", description = "게시 상태의 팁만 최신순으로 돌려줍니다.")
    @GetMapping
    fun query(
        @ParameterObject @Valid @ModelAttribute reqDto: QueryTipReqDto,
    ): PagedModel<TipResDto> = PagedModel(tipService.query(reqDto))

    @Operation(summary = "저장한 팁 목록", description = "내가 저장한 팁 중 게시 상태인 팁을 저장한 순서의 역순으로 돌려줍니다.")
    @GetMapping("/saved")
    fun querySaved(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @ParameterObject @Valid @ModelAttribute reqDto: PageReqDto,
    ): PagedModel<TipResDto> = PagedModel(tipService.querySaved(QuerySavedTipCommand(userId, reqDto)))

    @Operation(summary = "팁 조회", description = "게시 상태가 아니면 404입니다.")
    @GetMapping("/{tipId}")
    fun get(
        @PathVariable tipId: Long,
    ): TipResDto = tipService.get(tipId)

    @Operation(summary = "팁 저장", description = "이미 저장한 팁이면 그대로 둡니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PutMapping("/{tipId}/save")
    fun save(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @PathVariable tipId: Long,
    ) = tipService.save(TipUserReqDto(tipId, userId))

    @Operation(summary = "팁 저장 취소")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/{tipId}/save")
    fun unsave(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @PathVariable tipId: Long,
    ) = tipService.unsave(TipUserReqDto(tipId, userId))

    @Operation(summary = "팁 신고", description = "같은 팁을 다시 신고하면 409입니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/{tipId}/reports")
    fun report(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @PathVariable tipId: Long,
        @Valid @RequestBody reqDto: ReportTipReqDto,
    ): TipReportResDto = tipService.report(ReportTipCommand(tipId, userId, reqDto.reason))
}
