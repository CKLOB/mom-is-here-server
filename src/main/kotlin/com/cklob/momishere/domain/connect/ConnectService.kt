package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberLanguage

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

    /** 초대 웹 안내 페이지(/invite/{code})에 표시할 초대 상태를 조회한다. */
    fun getInvitePageStatus(code: String): InvitePageStatus

    /** 초대 웹 안내 페이지가 앱으로 넘길 초대 관계를 조회한다. 없는 코드면 null이다. */
    fun getInviteRelation(code: String): RelationType?

    /** 초대 웹 안내 페이지에 쓸 초대한 회원의 언어를 조회한다. 없는 코드면 null이다. */
    fun getInviteLanguage(code: String): MemberLanguage?
}
