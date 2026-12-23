package com.cklob.momishere.domain.routine

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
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
    @Operation(summary = "루틴 생성", description = "세탁·청소·분리수거 등 반복 작업을 며칠마다 또는 요일 반복으로 만들거나, dueOn에 한 번만 할 일을 만듭니다.")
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

    @Operation(summary = "루틴 수정", description = "이름, 반복, 알림 여부 중 보낸 것만 바꿉니다. 반복을 바꾸면 다음 예정일이 다시 계산됩니다.")
    @PatchMapping("/{routineId}")
    fun update(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable routineId: Long,
        @Valid @RequestBody reqDto: UpdateRoutineReqDto,
    ): RoutineResDto = routineService.updateRoutine(memberId, routineId, reqDto)

    @Operation(summary = "주기 제안 수락", description = "제안한 주기로 바꾸고 다음 예정일을 다시 계산합니다. 여러 번 보내도 한 번만 바뀝니다.")
    @PostMapping("/{routineId}/cycle-suggestion/accept")
    fun acceptCycleSuggestion(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable routineId: Long,
        @Valid @RequestBody reqDto: AcceptCycleSuggestionReqDto,
    ): RoutineResDto = routineService.acceptCycleSuggestion(memberId, routineId, reqDto.cycleDays)

    @Operation(summary = "주기 제안 거절", description = "주기를 그대로 두고, 새 완료 기록이 충분히 쌓일 때까지 다시 제안하지 않습니다.")
    @PostMapping("/{routineId}/cycle-suggestion/reject")
    fun rejectCycleSuggestion(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable routineId: Long,
    ): RoutineResDto = routineService.rejectCycleSuggestion(memberId, routineId)

    @Operation(summary = "완료 처리", description = "완료하면 다음 예정일이 다시 계산됩니다.")
    @PostMapping("/{routineId}/complete")
    fun complete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable routineId: Long,
        @Valid @RequestBody reqDto: CompleteRoutineReqDto,
    ): RoutineResDto = routineService.completeRoutine(memberId, routineId, reqDto.completedAt ?: Instant.now())

    @Operation(summary = "미루기", description = "완료로 치지 않고 다음 예정일만 미룹니다. 이미 밀린 루틴은 지금부터 셉니다.")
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
