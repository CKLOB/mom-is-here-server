package com.cklob.momishere.domain.consent

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "동의")
@RestController
@RequestMapping("/v1/consents")
class ConsentController(
    private val consentService: ConsentService,
) {
    @Operation(summary = "동의 항목 목록 조회", description = "항목별 현재 동의 상태를 돌려줍니다.")
    @GetMapping
    fun list(
        @AuthenticationPrincipal memberId: Long,
    ): List<ConsentResDto> = consentService.listConsents(memberId)

    @Operation(summary = "동의·철회", description = "항목 하나를 동의하거나 철회합니다. 이력으로 쌓입니다.")
    @PutMapping("/{consentType}")
    fun update(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable consentType: ConsentType,
        @Valid @RequestBody reqDto: UpdateConsentReqDto,
    ): ConsentResDto = consentService.updateConsent(memberId, consentType, reqDto.agreed)
}
