package com.cklob.momishere.domain.ai.chat

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "AI 대화")
@RestController
@RequestMapping("/v1/ai-conversations")
class ChatController(
    private val chatService: ChatService,
) {
    @Operation(
        summary = "대화 목록 조회",
        description = "보관 기간(기본 90일) 내 본인의 대화 목록을 최근 활동 순으로 커서 기반 페이지네이션하여 반환합니다.",
    )
    @GetMapping
    fun listConversations(
        @AuthenticationPrincipal memberId: Long,
        @ParameterObject @Valid @ModelAttribute reqDto: QueryConversationsReqDto,
    ): AiConversationListResDto = chatService.listConversations(reqDto.toServiceReqDto(memberId))

    @Operation(
        summary = "새 대화로 생활 질문",
        description = "새 대화를 만들고 AI 답변을 돌려줍니다. 이어서 질문할 때는 답변의 conversationId를 씁니다.",
    )
    @PostMapping
    fun start(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: SendChatMessageReqDto,
    ): ChatMessageResDto = chatService.send(reqDto.toServiceReqDto(memberId, conversationId = null))

    @Operation(summary = "대화에 이어서 생활 질문", description = "이전 메시지를 맥락으로 삼아 AI 답변을 돌려줍니다.")
    @PostMapping("/{conversationId}/messages")
    fun send(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable conversationId: Long,
        @Valid @RequestBody reqDto: SendChatMessageReqDto,
    ): ChatMessageResDto = chatService.send(reqDto.toServiceReqDto(memberId, conversationId))

    @Operation(summary = "대화 메시지 목록 조회", description = "질문과 답변을 오래된 순으로 돌려줍니다.")
    @GetMapping("/{conversationId}/messages")
    fun queryMessages(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable conversationId: Long,
    ): List<ChatMessageResDto> = chatService.queryMessages(QueryChatMessagesReqDto(memberId, conversationId))

    @Operation(summary = "대화 삭제", description = "본인의 대화와 포함된 메시지를 모두 삭제합니다.")
    @DeleteMapping("/{conversationId}")
    fun deleteConversation(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable conversationId: Long,
    ): ResponseEntity<Void> {
        chatService.deleteConversation(DeleteConversationReqDto(memberId, conversationId))
        return ResponseEntity.noContent().build()
    }
}
