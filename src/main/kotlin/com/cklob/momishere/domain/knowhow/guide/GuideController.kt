package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.routine.RoutineResDto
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
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "생활 가이드")
@RestController
@RequestMapping("/v1/guides")
class GuideController(
    private val guideService: GuideService,
) {
    @Operation(
        summary = "가이드 생성",
        description = "생활 질문이나 예정 작업에 맞춰 생활 지식에서 준비물과 단계별 안내를 만듭니다. 관련 지식이 없으면 404를 돌려줍니다.",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun create(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreateGuideReqDto,
    ): GuideResDto = guideService.createGuide(memberId, reqDto)

    @Operation(summary = "내 가이드 목록", description = "내가 만든 가이드를 최신순으로 돌려줍니다. 항목과 출처는 가이드 조회로 받습니다.")
    @GetMapping
    fun query(
        @AuthenticationPrincipal memberId: Long,
        @ParameterObject @Valid @ModelAttribute reqDto: QueryGuideReqDto,
    ): PagedModel<GuideSummaryResDto> = PagedModel(guideService.queryGuides(memberId, reqDto))

    @Operation(summary = "가이드 삭제", description = "본인의 가이드만 삭제할 수 있습니다. 가이드에서 만든 작업은 지우지 않습니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/{guideId}")
    fun delete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable guideId: Long,
    ) = guideService.deleteGuide(memberId, guideId)

    @Operation(summary = "가이드 조회")
    @GetMapping("/{guideId}")
    fun get(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable guideId: Long,
    ): GuideResDto = guideService.getGuide(memberId, guideId)

    @Operation(summary = "체크리스트 항목 체크", description = "준비물이나 단계의 완료 여부를 저장합니다.")
    @PatchMapping("/{guideId}/items/{itemId}/check")
    fun setItemChecked(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable guideId: Long,
        @PathVariable itemId: Long,
        @Valid @RequestBody reqDto: SetGuideItemCheckedReqDto,
    ): GuideResDto = guideService.setItemChecked(memberId, guideId, itemId, reqDto.checked)

    @Operation(summary = "가이드에서 작업 생성", description = "가이드 제목으로 반복 작업을 만들고 가이드에 연결합니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/{guideId}/routine")
    fun createRoutine(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable guideId: Long,
        @Valid @RequestBody reqDto: CreateRoutineFromGuideReqDto,
    ): RoutineResDto = guideService.createRoutine(memberId, guideId, reqDto)
}
