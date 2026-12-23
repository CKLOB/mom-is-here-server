package com.cklob.momishere.domain.bill

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "공과금·월세")
@RestController
@RequestMapping("/v1/bills")
class BillController(
    private val billService: BillService,
) {
    @Operation(summary = "공과금 목록 조회", description = "납부일이 가까운 순서입니다.")
    @GetMapping
    fun list(
        @AuthenticationPrincipal memberId: Long,
    ): List<BillResDto> = billService.list(memberId)

    @Operation(summary = "공과금 추가", description = "당일과 정한 날수 전의 아침 알림에 넣어 알립니다. 결제는 하지 않습니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun create(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: SaveBillReqDto,
    ): BillResDto = billService.create(memberId, reqDto)

    @Operation(summary = "공과금 수정")
    @PutMapping("/{billId}")
    fun update(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable billId: Long,
        @Valid @RequestBody reqDto: SaveBillReqDto,
    ): BillResDto = billService.update(memberId, billId, reqDto)

    @Operation(summary = "냈다고 표시", description = "표시한 납부일은 더 알리지 않고 nextDueOn이 다음 달로 넘어갑니다.")
    @PutMapping("/{billId}/paid")
    fun markPaid(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable billId: Long,
        @Valid @RequestBody reqDto: PayBillReqDto,
    ): BillResDto = billService.markPaid(memberId, billId, reqDto)

    @Operation(summary = "공과금 삭제")
    @DeleteMapping("/{billId}")
    fun delete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable billId: Long,
    ): ResponseEntity<Void> {
        billService.delete(memberId, billId)
        return ResponseEntity.noContent().build()
    }
}
