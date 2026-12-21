package com.cklob.momishere.domain.knowhow.tip

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

// ponytail: 회원에 운영자 권한이 없어 설정 플래그로만 연다. 기본값은 꺼짐이고, 꺼져 있으면 이 경로는 404다. 켜면 로그인한 모든 회원이 호출할 수 있다. 운영자 권한이 생기면 권한 검사로 바꾸고 플래그를 없앤다.
@ConditionalOnProperty(name = ["knowhow.tip.review-api-enabled"], havingValue = "true")
@Tag(name = "생활 팁 운영자 검토")
@RestController
@RequestMapping("/v1/admin/tips")
class TipReviewController(
    private val tipService: TipService,
) {
    @Operation(summary = "팁 검토 상태 변경", description = "검토 전·게시·숨김 상태와 미검증 표시, 숨김 사유를 바꿉니다.")
    @PatchMapping("/{tipId}/review")
    fun review(
        @PathVariable tipId: Long,
        @Valid @RequestBody reqDto: ReviewTipReqDto,
    ): TipResDto = tipService.review(ReviewTipCommand(tipId, reqDto))
}
