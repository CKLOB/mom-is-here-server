package com.cklob.momishere.domain.connect

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "부모에게 질문")
@RestController
@RequestMapping("/v1/parent-questions")
class ParentQuestionController(
    private val parentQuestionService: ParentQuestionService,
) {
    @Operation(
        summary = "부모에게 질문 보내기",
        description =
            "사용자가 승인한 질문을 부모로 연결된 사람에게 보내고 알림을 보냅니다. " +
                "등록된 부모가 없으면 409로 공통 가이드를 안내합니다.",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun ask(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: AskParentReqDto,
    ): ParentQuestionResDto = parentQuestionService.ask(memberId, reqDto)

    @Operation(
        summary = "질문에 답하기",
        description = "질문받은 부모만 한 번 답할 수 있습니다. addToFamilyKnowledge가 true면 답변을 가족 생활 팁(승인 대기)으로 등록합니다.",
    )
    @PostMapping("/{questionId}/answer")
    fun answer(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable questionId: Long,
        @Valid @RequestBody reqDto: AnswerParentQuestionReqDto,
    ): ParentQuestionResDto = parentQuestionService.answer(memberId, questionId, reqDto)

    @Operation(summary = "질문 삭제", description = "질문한 사람만 답변이 달리기 전에 지울 수 있습니다. 답변이 달렸으면 409입니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/{questionId}")
    fun delete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable questionId: Long,
    ) = parentQuestionService.delete(memberId, questionId)

    @Operation(summary = "질문 조회", description = "질문한 사람이나 질문받은 부모만 볼 수 있습니다.")
    @GetMapping("/{questionId}")
    fun get(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable questionId: Long,
    ): ParentQuestionResDto = parentQuestionService.get(memberId, questionId)

    @Operation(summary = "내가 보낸 질문 목록")
    @GetMapping("/sent")
    fun listSent(
        @AuthenticationPrincipal memberId: Long,
    ): List<ParentQuestionResDto> = parentQuestionService.listSent(memberId)

    @Operation(summary = "내가 받은 질문 목록")
    @GetMapping("/received")
    fun listReceived(
        @AuthenticationPrincipal memberId: Long,
    ): List<ParentQuestionResDto> = parentQuestionService.listReceived(memberId)
}
