package com.cklob.momishere.domain.ai.chat

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "AI 대화")
@RestController
@RequestMapping("/v1/ai-conversations")
class ChatController(
    private val chatService: ChatService,
) {
    @Operation(
        summary = "새 대화로 생활 질문",
        description = "새 대화를 만들고 AI 답변을 돌려줍니다. 이어서 질문할 때는 답변의 conversationId를 씁니다.",
    )
    @PostMapping
    fun start(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @Valid @RequestBody reqDto: SendChatMessageReqDto,
    ): ChatMessageResDto = chatService.send(reqDto.toServiceReqDto(userId, conversationId = null))

    @Operation(summary = "대화에 이어서 생활 질문", description = "이전 메시지를 맥락으로 삼아 AI 답변을 돌려줍니다.")
    @PostMapping("/{conversationId}/messages")
    fun send(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @PathVariable conversationId: Long,
        @Valid @RequestBody reqDto: SendChatMessageReqDto,
    ): ChatMessageResDto = chatService.send(reqDto.toServiceReqDto(userId, conversationId))

    @Operation(summary = "대화 메시지 목록 조회", description = "질문과 답변을 오래된 순으로 돌려줍니다.")
    @GetMapping("/{conversationId}/messages")
    fun queryMessages(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @PathVariable conversationId: Long,
    ): List<ChatMessageResDto> = chatService.queryMessages(QueryChatMessagesReqDto(userId, conversationId))
}
