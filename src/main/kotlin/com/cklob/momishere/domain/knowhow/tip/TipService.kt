package com.cklob.momishere.domain.knowhow.tip

import org.springframework.data.domain.Page

interface TipService {
    /** 검토 전 상태로 만든다. 제목이나 본문에 전화번호·이메일이 있으면 400이다. */
    fun create(command: CreateTipCommand): TipResDto

    /** 게시 상태의 팁만 돌려준다. */
    fun query(reqDto: QueryTipReqDto): Page<TipResDto>

    /** 게시 상태가 아니면 404다. */
    fun get(tipId: Long): TipResDto

    fun querySaved(command: QuerySavedTipCommand): Page<TipResDto>

    /** 내가 작성한 팁을 검토 상태와 무관하게 최신순으로 돌려준다. */
    fun queryMine(command: QueryMyTipCommand): Page<MyTipResDto>

    /** 본인이 작성한 팁만 삭제한다. 존재하지 않거나 본인 팁이 아니면 404다. */
    fun delete(reqDto: TipMemberReqDto)

    /** 이미 저장했으면 아무것도 하지 않는다. */
    fun save(reqDto: TipMemberReqDto)

    fun unsave(reqDto: TipMemberReqDto)

    /** 같은 사용자가 같은 팁을 다시 신고하면 409다. */
    fun report(command: ReportTipCommand): TipReportResDto

    /** 운영자 검토. 상태와 미검증 표시를 바꾼다. */
    fun review(command: ReviewTipCommand): TipResDto
}
