package com.cklob.momishere.domain.schedule

import io.swagger.v3.oas.annotations.Operation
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
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "일정")
@RestController
@RequestMapping("/v1/schedules")
class ScheduleController(
    private val scheduleService: ScheduleService,
) {
    @Operation(
        summary = "일정 목록 조회",
        description =
            "기간의 일정과 반복 예정일을 날짜순 한 목록으로 돌려줍니다. 62일, 현재 월 기준 전후 12개월까지 조회합니다. " +
                "밀린 반복은 오늘에 놓습니다. id는 kind와 함께 구분합니다.",
    )
    @GetMapping
    fun list(
        @AuthenticationPrincipal memberId: Long,
        @ParameterObject @Valid @ModelAttribute reqDto: ScheduleListReqDto,
    ): ScheduleListResDto = scheduleService.listSchedules(memberId, reqDto)

    @Operation(
        summary = "일정 추가",
        description = "repeat가 NONE이면 캘린더 일정(EVENT)으로, CYCLE이나 WEEKDAYS면 루틴(REPEAT)으로 저장합니다. 캘린더를 연동하지 않아도 됩니다.",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun create(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: SaveScheduleReqDto,
    ): ScheduleResDto = scheduleService.createSchedule(memberId, reqDto)

    @Operation(
        summary = "일정 수정",
        description =
            "보낸 값으로 모두 바꿉니다. 반복 여부를 바꾸면 400, 없거나 다른 회원의 일정이면 404, " +
                "휴대폰 캘린더에서 온 일정이면 409를 반환합니다.",
    )
    @PutMapping("/{kind}/{id}")
    fun update(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable kind: ScheduleKind,
        @PathVariable id: Long,
        @Valid @RequestBody reqDto: SaveScheduleReqDto,
    ): ScheduleResDto = scheduleService.updateSchedule(memberId, kind, id, reqDto)

    @Operation(summary = "일정 삭제", description = "반복하는 일정이면 모든 날짜에서 지웁니다. 없거나 다른 회원의 일정이면 404를 반환합니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/{kind}/{id}")
    fun delete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable kind: ScheduleKind,
        @PathVariable id: Long,
    ) = scheduleService.deleteSchedule(memberId, kind, id)
}
