package com.cklob.momishere.domain.knowhow.family

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "가족 생활 지식")
@RestController
@RequestMapping("/v1/family-recipes")
class FamilyRecipeController(
    private val familyRecipeService: FamilyRecipeService,
) {
    @Operation(
        summary = "가족 레시피·팁 등록",
        description = "등록하면 승인 대기 상태가 됩니다. 연결된 가족 한 명이 승인하면 냉장고 요리 추천에 쓰입니다.",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun register(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto = familyRecipeService.register(memberId, reqDto)

    @Operation(summary = "가족 레시피·팁 검색", description = "본인과 연결된 가족이 등록한 레시피와 팁을 최신순으로 찾습니다.")
    @GetMapping
    fun query(
        @AuthenticationPrincipal memberId: Long,
        @ParameterObject @Valid @ModelAttribute reqDto: QueryFamilyRecipeReqDto,
    ): List<FamilyRecipeResDto> = familyRecipeService.query(memberId, reqDto)

    @Operation(summary = "가족 레시피·팁 조회")
    @GetMapping("/{recipeId}")
    fun get(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable recipeId: Long,
    ): FamilyRecipeResDto = familyRecipeService.get(memberId, recipeId)

    @Operation(
        summary = "가족 레시피·팁 수정",
        description =
            "본인이 등록한 글만 수정할 수 있습니다. 보낸 내용으로 모두 바꾸며 kind는 바꿀 수 없습니다. " +
                "내용이 바뀌면 승인 대기로 돌아가 가족에게 다시 승인받을 때까지 추천에 쓰이지 않습니다.",
    )
    @PutMapping("/{recipeId}")
    fun update(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable recipeId: Long,
        @Valid @RequestBody reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto = familyRecipeService.update(memberId, recipeId, reqDto)

    @Operation(summary = "가족 레시피·팁 삭제", description = "본인이 등록한 글만 삭제할 수 있습니다. 존재하지 않거나 본인 글이 아니면 404입니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/{recipeId}")
    fun delete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable recipeId: Long,
    ) = familyRecipeService.delete(memberId, recipeId)

    @Operation(summary = "승인", description = "작성자와 연결된 가족만 승인할 수 있습니다. 본인 글은 승인할 수 없습니다. 보낸 version이 지금 내용과 다르면 409입니다.")
    @PostMapping("/{recipeId}/approve")
    fun approve(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable recipeId: Long,
        @Parameter(description = VERSION_DESCRIPTION) @RequestParam(required = false) version: Int?,
    ): FamilyRecipeResDto = familyRecipeService.approve(memberId, recipeId, version)

    @Operation(summary = "거절", description = "거절된 레시피는 추천에 쓰이지 않습니다. 보낸 version이 지금 내용과 다르면 409입니다.")
    @PostMapping("/{recipeId}/reject")
    fun reject(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable recipeId: Long,
        @Parameter(description = VERSION_DESCRIPTION) @RequestParam(required = false) version: Int?,
    ): FamilyRecipeResDto = familyRecipeService.reject(memberId, recipeId, version)

    private companion object {
        const val VERSION_DESCRIPTION = "화면에 보여준 레시피의 version입니다. 비우면 확인하지 않습니다."
    }
}
