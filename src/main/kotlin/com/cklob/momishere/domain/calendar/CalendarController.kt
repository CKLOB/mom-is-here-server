package com.cklob.momishere.domain.calendar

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

@Tag(name = "캘린더·날씨")
@RestController
@RequestMapping("/v1/calendar")
class CalendarController(
    private val calendarService: CalendarService,
) {
    @Operation(summary = "연동 설정 조회")
    @GetMapping("/settings")
    fun getSetting(
        @AuthenticationPrincipal memberId: Long,
    ): CalendarSettingResDto = calendarService.getSetting(memberId)

    @Operation(
        summary = "연동 설정 변경",
        description = "켜려면 캘린더 연동 동의가 있어야 합니다. 끄면 휴대폰에서 온 일정을 지우고 직접 적은 일정과 지역 설정은 남깁니다.",
    )
    @PutMapping("/settings")
    fun updateSetting(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: UpdateCalendarSettingReqDto,
    ): CalendarSettingResDto = calendarService.updateSetting(memberId, reqDto)

    @Operation(
        summary = "일정 추가",
        description =
            "externalId가 없으면 직접 적은 일정으로 새로 만들고, 연동하지 않아도 됩니다. " +
                "externalId가 있으면 휴대폰 캘린더에서 온 일정으로 보고, 연동과 동의가 있을 때만 받아 같은 식별자의 일정을 갱신합니다.",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/events")
    fun addEvent(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreateCalendarEventReqDto,
    ): CalendarEventResDto = calendarService.addEvent(memberId, reqDto)

    @Operation(
        summary = "일정 수정",
        description =
            "직접 적은 일정을 보낸 값으로 모두 바꿉니다. 없거나 다른 회원의 일정이면 404, " +
                "휴대폰 캘린더에서 온 일정이면 409를 반환합니다.",
    )
    @PutMapping("/events/{id}")
    fun updateEvent(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable id: Long,
        @Valid @RequestBody reqDto: UpdateCalendarEventReqDto,
    ): CalendarEventResDto = calendarService.updateEvent(memberId, id, reqDto)

    @Operation(
        summary = "일정 삭제",
        description = "본인이 등록한 일정만 삭제합니다. 존재하지 않거나 다른 회원의 일정이면 404를 반환합니다.",
    )
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/events/{id}")
    fun deleteEvent(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable id: Long,
    ) = calendarService.deleteEvent(memberId, id)

    @Operation(
        summary = "오늘 일정·날씨 조회",
        description = "연동하지 않았거나 동의가 없으면 직접 적은 일정만 돌려줍니다. 날씨는 지역 설정만 있으면 계속 돌려줍니다.",
    )
    @GetMapping("/today")
    fun getToday(
        @AuthenticationPrincipal memberId: Long,
    ): TodayResDto = calendarService.getToday(memberId)

    @Operation(
        summary = "월간 일정·집안일 조회",
        description =
            "해당 월의 일정과 루틴 기반 집안일 예정일을 날짜별로 돌려줍니다. " +
                "조회 범위는 현재 월 기준 전후 12개월이며, 일정·집안일이 모두 없는 날은 생략됩니다. " +
                "캘린더 연동이 꺼져 있거나 동의가 없으면 휴대폰에서 온 일정은 제외됩니다.",
    )
    @GetMapping("/month")
    fun getMonth(
        @AuthenticationPrincipal memberId: Long,
        @ParameterObject @Valid @ModelAttribute reqDto: CalendarMonthReqDto,
    ): CalendarMonthResDto = calendarService.getMonth(memberId, reqDto)
}
