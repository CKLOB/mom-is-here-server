package com.cklob.momishere.domain.notification

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "알림")
@RestController
@RequestMapping("/v1/notifications")
class NotificationController(
    private val notificationService: NotificationService,
) {
    @Operation(summary = "알림 설정 조회")
    @GetMapping("/settings")
    fun getSetting(
        @AuthenticationPrincipal memberId: Long,
    ): NotificationSettingResDto = notificationService.getSetting(memberId)

    @Operation(summary = "알림 설정 변경", description = "강도, 조용한 시간, 끄기를 설정합니다.")
    @PutMapping("/settings")
    fun updateSetting(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: UpdateNotificationSettingReqDto,
    ): NotificationSettingResDto = notificationService.updateSetting(memberId, reqDto)

    @Operation(summary = "알림 미루기", description = "지정한 분(minutes) 동안 알림을 보내지 않습니다.")
    @PostMapping("/settings/snooze")
    fun snooze(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: SnoozeReqDto,
    ): NotificationSettingResDto = notificationService.snooze(memberId, reqDto.minutes)

    @Operation(summary = "디바이스 토큰 등록", description = "푸시를 받을 기기 토큰을 등록합니다. 이미 등록된 토큰이면 소유자를 바꿉니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/device-tokens")
    fun registerDeviceToken(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: RegisterDeviceTokenReqDto,
    ): ResponseEntity<Void> {
        notificationService.registerDeviceToken(memberId, reqDto)
        return ResponseEntity.status(HttpStatus.CREATED).build()
    }
}
