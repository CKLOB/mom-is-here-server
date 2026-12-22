package com.cklob.momishere.domain.checkincall

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "안부 전화")
@RestController
@RequestMapping("/v1/check-in-calls")
class CheckInCallController(
    private val checkInCallService: CheckInCallService,
) {
    @Operation(summary = "안부 전화 설정 조회", description = "엄마 안부 전화(수신 화면) 설정을 반환합니다. 설정한 적 없으면 꺼짐(enabled=false) 기본값을 돌려줍니다.")
    @GetMapping("/settings")
    fun getSetting(
        @AuthenticationPrincipal memberId: Long,
    ): CheckInCallSettingResDto = checkInCallService.getSetting(memberId)

    @Operation(summary = "안부 전화 설정 변경", description = "켜기/끄기, 주기, 선호 시간대, 방해 금지 시간, 미루기 시각을 저장합니다.")
    @PutMapping("/settings")
    fun updateSetting(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: UpdateCheckInCallSettingReqDto,
    ): CheckInCallSettingResDto = checkInCallService.updateSetting(memberId, reqDto)

    @Operation(
        summary = "안부 전화 테스트 발신",
        description =
            "QA용입니다. 로그인한 본인에게 지금 바로 안부 전화를 겁니다. 켜짐 여부, 시간대, 주기, 방해 금지, 미루기는 보지 않습니다. " +
                "오늘 기록이 있으면 지우고 새 ID로 다시 겁니다. 서버의 허용 목록에 없는 회원은 404입니다. " +
                "전화용 토큰(IOS_VOIP, ANDROID)이 없거나 이미 울리는 중이면 409입니다.",
    )
    @PostMapping("/test")
    @ResponseStatus(HttpStatus.CREATED)
    fun dispatchTest(
        @AuthenticationPrincipal memberId: Long,
    ): CheckInCallResDto = checkInCallService.dispatchTestCheckInCall(memberId)

    @Operation(summary = "안부 전화 거절", description = "수신 대기(REQUESTED) 중인 본인 안부 전화 요청을 거절(DECLINED) 처리합니다.")
    @PostMapping("/{id}/decline")
    fun decline(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable id: Long,
    ): CheckInCallResDto = checkInCallService.decline(memberId, id)
}
