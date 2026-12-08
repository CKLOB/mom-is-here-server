package com.cklob.momishere.domain.ai

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "AI 안내 스타일")
@RestController
@RequestMapping("/v1/ai/style")
class AiStyleController(
    private val aiStyleService: AiStyleService,
) {
    @Operation(summary = "내 안내 스타일 조회", description = "설정하지 않았으면 기본 스타일(부드러운 안내)을 돌려줍니다.")
    @GetMapping
    fun get(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
    ): AiStyleResDto = aiStyleService.get(GetAiStyleReqDto(userId = userId))

    @Operation(summary = "내 안내 스타일 변경", description = "바꾼 스타일은 다음 AI 답변부터 적용됩니다.")
    @PutMapping
    fun update(
        // ponytail: 임시 사용자 식별, #6 인증 머지 후 교체
        @RequestHeader("X-User-Id") userId: Long,
        @Valid @RequestBody reqDto: UpdateAiStyleBodyReqDto,
    ): AiStyleResDto = aiStyleService.update(UpdateAiStyleReqDto(userId = userId, style = requireNotNull(reqDto.style)))
}
