package com.cklob.momishere.domain.ai.memory

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "AI 기억")
@RestController
@RequestMapping("/v1/ai-memories")
class MemoryController(
    private val memoryService: MemoryService,
) {
    @Operation(
        summary = "기억한 내용 목록",
        description = "채팅과 통화에서 말해 AI가 기억하는 생활 사실을 최신순으로 돌려줍니다. 기억을 켜고 끄는 것은 AI_MEMORY 동의로 합니다.",
    )
    @GetMapping
    fun list(
        @AuthenticationPrincipal memberId: Long,
    ): List<MemoryResDto> = memoryService.list(memberId)

    @Operation(summary = "기억한 내용 삭제", description = "본인의 기억 하나를 지웁니다. 지운 내용은 다시 말해도 저장하지 않습니다. 없으면 404입니다.")
    @DeleteMapping("/{memoryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable memoryId: Long,
    ) = memoryService.delete(memberId, memoryId)

    @Operation(summary = "기억한 내용 전체 삭제", description = "본인의 기억을 모두 지웁니다. 지운 내용은 다시 말해도 저장하지 않습니다. 기억하기는 계속 켜져 있습니다.")
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteAll(
        @AuthenticationPrincipal memberId: Long,
    ) = memoryService.deleteAll(memberId)
}
