package com.cklob.momishere.domain.knowhow.tip

import org.springframework.data.domain.Page

interface TipService {
    /** 검토 전 상태로 만든다. 제목, 본문, 출처에 전화번호·이메일이 있으면 400이다. */
    fun create(command: CreateTipCommand): TipResDto

    /** 본인 팁의 내용을 바꾸고 다시 검토받는다. 운영자에게 넘어간 팁은 운영자를 기다린다. 바뀐 내용이 없으면 상태를 그대로 둔다. 존재하지 않거나 본인 팁이 아니면 404다. */
    fun update(command: UpdateTipCommand): TipResDto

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

    /** 같은 사용자가 같은 팁을 다시 신고하면 409다. 신고가 [REPORTS_PER_RECHECK]건 쌓일 때마다 운영자에게 알리고, 게시한 채로 다시 판정한다. */
    fun report(command: ReportTipCommand): TipReportResDto

    /** 운영자 검토. 상태와 미검증 표시를 바꾼다. 게시하거나 숨기면 글쓴이에게 알린다. */
    fun review(command: ReviewTipCommand): TipResDto
}
