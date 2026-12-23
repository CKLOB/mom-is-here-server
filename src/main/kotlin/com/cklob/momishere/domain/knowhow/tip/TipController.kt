package com.cklob.momishere.domain.knowhow.tip

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
import org.springframework.data.web.PagedModel
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "생활 팁 공유")
@RestController
@RequestMapping("/v1/tips")
class TipController(
    private val tipService: TipService,
) {
    @Operation(summary = "팁 게시", description = "검토 전 상태로 저장합니다. AI가 곧 판정해 게시하거나 숨기고, 애매하면 운영자가 검토합니다. 게시되어야 공개 검색에 나옵니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun create(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreateTipReqDto,
    ): TipResDto = tipService.create(CreateTipCommand(memberId, reqDto))

    @Operation(summary = "팁 검색", description = "게시 상태의 팁만 최신순으로 돌려줍니다.")
    @GetMapping
    fun query(
        @ParameterObject @Valid @ModelAttribute reqDto: QueryTipReqDto,
    ): PagedModel<TipResDto> = PagedModel(tipService.query(reqDto))

    @Operation(summary = "저장한 팁 목록", description = "내가 저장한 팁 중 게시 상태인 팁을 저장한 순서의 역순으로 돌려줍니다.")
    @GetMapping("/saved")
    fun querySaved(
        @AuthenticationPrincipal memberId: Long,
        @ParameterObject @Valid @ModelAttribute reqDto: PageReqDto,
    ): PagedModel<TipResDto> = PagedModel(tipService.querySaved(QuerySavedTipCommand(memberId, reqDto)))

    @Operation(
        summary = "내가 쓴 팁 목록",
        description = "내가 작성한 팁을 최신순으로 돌려줍니다. 검토 전·게시·숨김 상태를 모두 포함합니다.",
    )
    @GetMapping("/mine")
    fun queryMine(
        @AuthenticationPrincipal memberId: Long,
        @ParameterObject @Valid @ModelAttribute reqDto: PageReqDto,
    ): PagedModel<MyTipResDto> = PagedModel(tipService.queryMine(QueryMyTipCommand(memberId, reqDto)))

    @Operation(summary = "팁 조회", description = "게시 상태가 아니면 404입니다.")
    @GetMapping("/{tipId}")
    fun get(
        @PathVariable tipId: Long,
    ): TipResDto = tipService.get(tipId)

    @Operation(
        summary = "팁 수정",
        description =
            "본인이 작성한 팁만 수정할 수 있습니다. 내용이 바뀌면 검토 전 상태로 돌아가 다시 검토받습니다. " +
                "운영자가 숨겼거나 여러 번 거절된 팁은 운영자가 검토합니다. " +
                "바뀐 내용이 없으면 그대로 둡니다. 존재하지 않거나 본인 팁이 아니면 404입니다.",
    )
    @PutMapping("/{tipId}")
    fun update(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable tipId: Long,
        @Valid @RequestBody reqDto: CreateTipReqDto,
    ): TipResDto = tipService.update(UpdateTipCommand(tipId, memberId, reqDto))

    @Operation(summary = "팁 삭제", description = "본인이 작성한 팁만 삭제할 수 있습니다. 존재하지 않거나 본인 팁이 아니면 404입니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/{tipId}")
    fun delete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable tipId: Long,
    ) = tipService.delete(TipMemberReqDto(tipId, memberId))

    @Operation(summary = "팁 저장", description = "이미 저장한 팁이면 그대로 둡니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PutMapping("/{tipId}/save")
    fun save(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable tipId: Long,
    ) = tipService.save(TipMemberReqDto(tipId, memberId))

    @Operation(summary = "팁 저장 취소")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/{tipId}/save")
    fun unsave(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable tipId: Long,
    ) = tipService.unsave(TipMemberReqDto(tipId, memberId))

    @Operation(summary = "팁 신고", description = "같은 팁을 다시 신고하면 409입니다. 여러 회원이 신고하면 다시 검토합니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/{tipId}/reports")
    fun report(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable tipId: Long,
        @Valid @RequestBody reqDto: ReportTipReqDto,
    ): TipReportResDto = tipService.report(ReportTipCommand(tipId, memberId, reqDto.reason))
}
