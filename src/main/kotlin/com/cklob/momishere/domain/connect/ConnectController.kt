package com.cklob.momishere.domain.connect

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

@Tag(name = "사람 연결")
@RestController
@RequestMapping("/v1/connections")
class ConnectController(
    private val connectService: ConnectService,
) {
    @Operation(
        summary = "초대 코드 발급",
        description = "이미 아는 사람에게 전달할 초대 코드를 만듭니다. 7일 뒤 만료되며, 초대 링크 도메인이 설정돼 있으면 shareUrl을 함께 돌려줍니다.",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/invites")
    fun createInvite(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreateInviteReqDto,
    ): InviteResDto = connectService.createInvite(memberId, reqDto)

    @Operation(summary = "초대 수락", description = "수락하면 초대한 사람과 연결됩니다.")
    @PostMapping("/invites/{code}/accept")
    fun acceptInvite(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable code: String,
    ): ConnectionResDto = connectService.acceptInvite(memberId, code)

    @Operation(summary = "초대 거절")
    @PostMapping("/invites/{code}/reject")
    fun rejectInvite(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable code: String,
    ): ResponseEntity<Void> {
        connectService.rejectInvite(memberId, code)
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "연결 목록 조회")
    @GetMapping
    fun list(
        @AuthenticationPrincipal memberId: Long,
    ): List<ConnectionResDto> = connectService.listConnections(memberId)

    @Operation(summary = "공유 권한 변경", description = "내 일상을 상대에게 공유할지 바꿉니다. 상대의 설정과 상대가 보낸 소식은 그대로입니다.")
    @PatchMapping("/{connectionId}")
    fun updateSharePermission(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable connectionId: Long,
        @Valid @RequestBody reqDto: UpdateSharePermissionReqDto,
    ): ConnectionResDto = connectService.updateSharePermission(memberId, connectionId, reqDto)

    @Operation(summary = "연결 해제", description = "해제하면 공유가 즉시 끊깁니다.")
    @DeleteMapping("/{connectionId}")
    fun disconnect(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable connectionId: Long,
    ): ResponseEntity<Void> {
        connectService.disconnect(memberId, connectionId)
        return ResponseEntity.noContent().build()
    }
}
