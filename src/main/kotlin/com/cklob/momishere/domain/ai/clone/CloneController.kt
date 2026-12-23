package com.cklob.momishere.domain.ai.clone

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "AI 부모 클론")
@RestController
@RequestMapping("/v1/ai-clones")
class CloneController(
    private val cloneService: CloneService,
) {
    @Operation(
        summary = "부모 클론 생성 요청",
        description = "자녀가 부모로 연결된 사람에게 클론 생성을 요청합니다. 자녀의 CLONE 동의가 필요합니다.",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun request(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: RequestCloneBodyReqDto,
    ): CloneResDto =
        cloneService.request(
            RequestCloneReqDto(
                childId = memberId,
                connectionId = requireNotNull(reqDto.connectionId),
                parentLabel = requireNotNull(reqDto.parentLabel),
            ),
        )

    @Operation(summary = "내 클론 목록 조회", description = "자녀나 부모로 참여한 클론을 최신순으로 돌려줍니다.")
    @GetMapping
    fun list(
        @AuthenticationPrincipal memberId: Long,
    ): List<CloneResDto> = cloneService.list(ListClonesReqDto(memberId))

    @Operation(summary = "클론 생성 동의", description = "부모가 클론 생성에 동의합니다. 부모의 CLONE 동의가 필요합니다.")
    @PostMapping("/{cloneId}/consent")
    fun consent(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable cloneId: Long,
    ): CloneResDto = cloneService.consent(CloneTargetReqDto(memberId, cloneId))

    @Operation(summary = "AI 인터뷰 질문과 답변 조회", description = "부모만 조회할 수 있습니다.")
    @GetMapping("/{cloneId}/interview")
    fun getInterview(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable cloneId: Long,
    ): CloneInterviewResDto = cloneService.getInterview(CloneTargetReqDto(memberId, cloneId))

    @Operation(
        summary = "AI 인터뷰 답변 저장",
        description =
            "부모가 질문에 답합니다. 같은 질문에 다시 답하면 덮어쓰고, 만들어 둔 프로필 초안은 지웁니다. " +
                "활성 클론에 답하면 활성 상태를 유지하고, 승인하기 전에는 AI 답변에 쓰지 않습니다. 부모의 CLONE 동의가 필요합니다.",
    )
    @PutMapping("/{cloneId}/interview/answers/{questionNo}")
    fun answer(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable cloneId: Long,
        @PathVariable questionNo: Int,
        @Valid @RequestBody reqDto: AnswerInterviewBodyReqDto,
    ): CloneInterviewResDto = cloneService.answer(AnswerInterviewReqDto(memberId, cloneId, questionNo, reqDto.answer.trim()))

    @Operation(
        summary = "프로필 초안 생성",
        description =
            "인터뷰 답변을 AI가 생활 방식·조언·표현으로 정리합니다. 부모 답변에 그대로 있는 구절을 인용한 항목만 남깁니다. " +
                "활성 클론이면 더하거나 고친 답변만 정리합니다. 부모의 CLONE 동의가 필요합니다.",
    )
    @PostMapping("/{cloneId}/profile")
    fun generateProfile(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable cloneId: Long,
    ): CloneProfileResDto = cloneService.generateProfile(CloneTargetReqDto(memberId, cloneId))

    @Operation(summary = "프로필 조회", description = "부모만 조회할 수 있습니다. 검토할 초안과 승인한 항목을 돌려줍니다.")
    @GetMapping("/{cloneId}/profile")
    fun getProfile(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable cloneId: Long,
    ): CloneProfileResDto = cloneService.getProfile(CloneTargetReqDto(memberId, cloneId))

    @Operation(
        summary = "프로필 승인",
        description =
            "부모가 고른 항목만 승인하고 클론을 활성화합니다. 승인한 항목만 AI 답변에 쓰입니다. " +
                "이미 활성이면 전에 승인한 항목에 합칩니다. 분류마다 20개까지 승인할 수 있습니다.",
    )
    @PostMapping("/{cloneId}/approve")
    fun approve(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable cloneId: Long,
        @Valid @RequestBody reqDto: ApproveProfileBodyReqDto,
    ): CloneProfileResDto = cloneService.approve(ApproveProfileReqDto(memberId, cloneId, reqDto.itemIds))

    @Operation(
        summary = "클론 사용 끄기와 켜기",
        description =
            "부모만 할 수 있습니다. 끄면 이 자녀의 AI 채팅과 통화에서 부모의 프로필, 가족 지식, 음색과 지난 답변을 쓰지 않습니다. " +
                "프로필과 답변은 지우지 않으며 다시 켜면 돌아옵니다.",
    )
    @PutMapping("/{cloneId}/enabled")
    fun setEnabled(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable cloneId: Long,
        @Valid @RequestBody reqDto: SetCloneEnabledBodyReqDto,
    ): CloneResDto = cloneService.setEnabled(SetCloneEnabledReqDto(memberId, cloneId, requireNotNull(reqDto.enabled)))

    @Operation(
        summary = "클론 해제",
        description = "자녀나 부모가 클론을 해제합니다. 인터뷰 답변과 프로필을 지우고, 이후 AI 답변은 기본 AI로 전환됩니다.",
    )
    @PostMapping("/{cloneId}/release")
    fun release(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable cloneId: Long,
    ): ResponseEntity<Void> {
        cloneService.release(CloneTargetReqDto(memberId, cloneId))
        return ResponseEntity.noContent().build()
    }
}
