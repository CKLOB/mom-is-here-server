package com.cklob.momishere.domain.connect

interface ConnectService {
    fun createInvite(
        inviterId: Long,
        reqDto: CreateInviteReqDto,
    ): InviteResDto

    /** 초대를 수락하면 두 회원이 연결된다. */
    fun acceptInvite(
        memberId: Long,
        code: String,
    ): ConnectionResDto

    fun rejectInvite(
        memberId: Long,
        code: String,
    )

    fun listConnections(memberId: Long): List<ConnectionResDto>

    fun updateSharePermission(
        memberId: Long,
        connectionId: Long,
        reqDto: UpdateSharePermissionReqDto,
    ): ConnectionResDto

    /** 관계를 해제한다. 해제 즉시 공유가 끊긴다. */
    fun disconnect(
        memberId: Long,
        connectionId: Long,
    )
}
