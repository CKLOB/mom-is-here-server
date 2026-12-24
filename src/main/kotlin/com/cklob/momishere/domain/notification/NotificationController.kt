package com.cklob.momishere.domain.notification

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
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
    @Operation(summary = "알림 목록 조회", description = "본인 알림을 최신순으로 커서 기반 페이지네이션하여 반환합니다.")
    @GetMapping
    fun listNotifications(
        @AuthenticationPrincipal memberId: Long,
        @ParameterObject @Valid @ModelAttribute reqDto: QueryNotificationHistoryReqDto,
    ): NotificationHistoryListResDto = notificationService.listNotifications(memberId, reqDto)

    @Operation(summary = "안 읽은 알림 수 조회", description = "헤더 뱃지에 표시할 안 읽은 알림 수를 반환합니다.")
    @GetMapping("/unread-count")
    fun getUnreadCount(
        @AuthenticationPrincipal memberId: Long,
    ): UnreadNotificationCountResDto = notificationService.getUnreadCount(memberId)

    @Operation(summary = "알림 한 건 읽음 처리", description = "본인 알림 한 건을 읽음 처리합니다. 이미 읽은 알림이면 기존 읽음 시각을 유지합니다.")
    @PatchMapping("/{id}/read")
    fun markAsRead(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable id: Long,
    ): NotificationHistoryResDto = notificationService.markAsRead(memberId, id)

    @Operation(summary = "알림 전체 읽음 처리", description = "안 읽은 본인 알림을 모두 읽음 처리합니다.")
    @PostMapping("/read-all")
    fun markAllAsRead(
        @AuthenticationPrincipal memberId: Long,
    ): ReadAllNotificationsResDto = notificationService.markAllAsRead(memberId)

    @Operation(summary = "알림 설정 조회")
    @GetMapping("/settings")
    fun getSetting(
        @AuthenticationPrincipal memberId: Long,
    ): NotificationSettingResDto = notificationService.getSetting(memberId)

    @Operation(
        summary = "알림 설정 변경",
        description =
            "전체 끄기, 강도, 조용한 시간, 종류별 받기 설정(careEnabled, familyEnabled, eventReminderEnabled, wakeUpProposalEnabled)을 변경합니다. " +
                "종류별 받기 설정은 생략하면 기존 값을 유지합니다.",
    )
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

    @Operation(
        summary = "디바이스 토큰 삭제",
        description = "본인 소유 기기 토큰을 지웁니다. 로그아웃 직전에 호출해 로그아웃 뒤 알림·안부 전화가 가지 않게 합니다. 이미 없거나 다른 회원 소유면 그대로 204를 반환합니다.",
    )
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @DeleteMapping("/device-tokens")
    fun deleteDeviceToken(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: DeleteDeviceTokenReqDto,
    ) {
        notificationService.deleteDeviceToken(memberId, reqDto.token)
    }
}
