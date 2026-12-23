package com.cklob.momishere.domain.ai.clone

interface CloneService {
    /** 자녀가 PARENT 연결의 상대에게 클론 생성을 요청한다. 자녀의 CLONE 동의가 필요하다. */
    fun request(reqDto: RequestCloneReqDto): CloneResDto

    /** 내가 자녀나 부모로 참여한 클론을 최신순으로 돌려준다. */
    fun list(reqDto: ListClonesReqDto): List<CloneResDto>

    /** 부모가 클론 생성에 동의한다. 부모의 CLONE 동의가 필요하다. */
    fun consent(reqDto: CloneTargetReqDto): CloneResDto

    fun getInterview(reqDto: CloneTargetReqDto): CloneInterviewResDto

    /** 부모가 인터뷰 질문에 답한다. 같은 질문에 다시 답하면 덮어쓴다. 활성 클론이면 활성 상태를 유지하고 승인을 기다리는 답변으로 남긴다. */
    fun answer(reqDto: AnswerInterviewReqDto): CloneInterviewResDto

    /** 인터뷰 답변으로 프로필 초안을 만든다. 부모 답변에 그대로 있는 구절을 인용한 항목만 남긴다. 활성 클론이면 더하거나 고친 답변만 쓴다. */
    fun generateProfile(reqDto: CloneTargetReqDto): CloneProfileResDto

    fun getProfile(reqDto: CloneTargetReqDto): CloneProfileResDto

    /** 부모가 고른 항목만 승인하고 클론을 활성화한다. 이미 활성이면 승인해 둔 항목에 합친다. */
    fun approve(reqDto: ApproveProfileReqDto): CloneProfileResDto

    /** 부모가 활성 클론의 사용을 끄거나 켠다. 프로필과 답변은 지우지 않는다. */
    fun setEnabled(reqDto: SetCloneEnabledReqDto): CloneResDto

    /** 자녀나 부모가 클론을 해제한다. 인터뷰 답변과 프로필을 지운다. */
    fun release(reqDto: CloneTargetReqDto)

    /**
     * AI 답변에 쓸 승인된 프로필. 활성 상태이고 부모가 끄지 않았고 두 사람의 동의와 PARENT 연결이 남아 있을 때만 돌려준다.
     * 아니면 빈 목록을 돌려주어 기본 AI로 답하게 한다.
     */
    fun findUsableProfile(reqDto: FindUsableProfileReqDto): List<CloneProfileItem>

    /** [findUsableProfile]과 같은 조건에서 클론의 부모 회원 ID와 승인된 프로필을 함께 돌려준다. 쓸 수 없으면 null이다. */
    fun findUsableClone(reqDto: FindUsableProfileReqDto): UsableClone?

    /**
     * 이 자녀의 AI에 쓰지 말라고 한 부모들. 이 부모의 가족 팁·레시피와 음색도 이 자녀의 AI에 쓰지 않는다.
     * 자녀가 클론을 해제하거나 다시 요청해도 부모가 켜거나 새 클론을 승인할 때까지 남는다.
     */
    fun findPausedParentIds(childId: Long): Set<Long>
}
