package com.cklob.momishere.domain.routine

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
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

@Tag(name = "집안일 루틴")
@RestController
@RequestMapping("/v1/routines")
class RoutineController(
    private val routineService: RoutineService,
) {
    @Operation(summary = "루틴 생성", description = "세탁·청소·분리수거 등 반복 작업과 초기 주기를 만듭니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun create(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreateRoutineReqDto,
    ): RoutineResDto = routineService.createRoutine(memberId, reqDto)

    @Operation(summary = "루틴 목록 조회")
    @GetMapping
    fun list(
        @AuthenticationPrincipal memberId: Long,
    ): List<RoutineResDto> = routineService.listRoutines(memberId)

    @Operation(summary = "완료 처리", description = "완료하면 다음 예정일이 다시 계산됩니다.")
    @PostMapping("/{routineId}/complete")
    fun complete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable routineId: Long,
        @Valid @RequestBody reqDto: CompleteRoutineReqDto,
    ): RoutineResDto = routineService.completeRoutine(memberId, routineId, reqDto.completedAt ?: Instant.now())

    @Operation(summary = "미루기", description = "완료로 치지 않고 다음 예정일만 미룹니다.")
    @PostMapping("/{routineId}/postpone")
    fun postpone(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable routineId: Long,
        @Valid @RequestBody reqDto: PostponeRoutineReqDto,
    ): RoutineResDto = routineService.postponeRoutine(memberId, routineId, reqDto.days)

    @Operation(summary = "루틴 삭제")
    @DeleteMapping("/{routineId}")
    fun delete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable routineId: Long,
    ): ResponseEntity<Void> {
        routineService.deleteRoutine(memberId, routineId)
        return ResponseEntity.noContent().build()
    }
}
