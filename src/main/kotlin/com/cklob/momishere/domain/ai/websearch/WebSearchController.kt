package com.cklob.momishere.domain.ai.websearch

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "AI 웹에서 찾아보기")
@RestController
@RequestMapping("/v1/ai/web-search")
class WebSearchController(
    private val webSearchService: WebSearchService,
) {
    @Operation(summary = "내 웹에서 찾아보기 설정 조회", description = "바꾼 적이 없으면 켜짐입니다. available이 false면 서버가 아직 이 기능을 켜지 않은 것입니다.")
    @GetMapping
    fun get(
        @AuthenticationPrincipal memberId: Long,
    ): WebSearchSettingResDto = webSearchService.get(memberId)

    @Operation(summary = "내 웹에서 찾아보기 설정 변경", description = "끄면 다음 질문과 다음에 시작하는 통화부터 찾지 않습니다. 이미 받은 답변의 출처는 남습니다.")
    @PutMapping
    fun update(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: UpdateWebSearchSettingReqDto,
    ): WebSearchSettingResDto = webSearchService.update(memberId, requireNotNull(reqDto.enabled))
}
