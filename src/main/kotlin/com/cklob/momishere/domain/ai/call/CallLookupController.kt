package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.ai.context.LifeContextService
import io.swagger.v3.oas.annotations.Hidden
import jakarta.validation.Valid
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** AI 서비스가 통화 중에 이번 말에 필요한 기록을 찾을 때 부른다 (ADR 0028). 인증은 SecurityConfig의 `/internal` 필터 체인이 하고, 회원은 요청이 아니라 통화에서 찾는다. */
@Hidden
@RestController
@RequestMapping("/internal/ai-calls/{callId}/lookup")
@ConditionalOnProperty(name = ["ai.records.enabled"], havingValue = "true")
class CallLookupController(
    private val aiCallService: AiCallService,
    private val lifeContextService: LifeContextService,
    private val callMemoService: CallMemoService,
) {
    @PostMapping
    fun lookUp(
        @PathVariable callId: Long,
        @Valid @RequestBody reqDto: CallLookupReqDto,
    ): CallLookupResDto {
        val memberId = aiCallService.findOngoingMemberId(callId)
        val familyItemIds = mutableSetOf<Long>()
        val lookup = lifeContextService.lookUp(memberId, reqDto.question, reqDto.previousQuestion, familyItemIds)
        // 근거를 남기지 못하면 기록도 주지 않는다. 철회한 가족의 글이 든 요약을 다시 쓰게 된다.
        callMemoService.addFamilyItemIds(callId, familyItemIds)
        return CallLookupResDto(lookup)
    }
}
