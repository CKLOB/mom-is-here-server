package com.cklob.momishere.domain.dailycare

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "안심 신호")
@RestController
@RequestMapping("/v1/wellbeing")
class WellbeingController(
    private val dailyCareService: DailyCareService,
) {
    @Operation(
        summary = "부모님께 잘 지낸다고 전하기",
        description = "연결된 부모에게 오늘 잘 지낸다는 말만 전합니다. 하루 한 번이고, 오늘 이미 전했으면 sent가 false입니다. 연결된 부모가 없거나 모두 일상 공유가 꺼져 있으면 409입니다.",
    )
    @PostMapping
    fun send(
        @AuthenticationPrincipal memberId: Long,
    ): WellbeingResDto = dailyCareService.sendWellbeing(memberId)
}
