package com.cklob.momishere.domain.connect

interface ParentQuestionService {
    /** 사용자가 승인한 질문을 부모로 연결된 사람에게 보내고 알림을 보낸다. */
    fun ask(
        memberId: Long,
        reqDto: AskParentReqDto,
    ): ParentQuestionResDto

    /** 질문받은 부모가 답한다. 부모가 동의하면 답변을 가족 생활 팁으로 등록한다. */
    fun answer(
        memberId: Long,
        questionId: Long,
        reqDto: AnswerParentQuestionReqDto,
    ): ParentQuestionResDto

    /** 질문한 사람이 답변이 달리기 전에 지운다. 답변이 달렸으면 409다. */
    fun delete(
        memberId: Long,
        questionId: Long,
    )

    /** 질문한 사람이나 질문받은 부모만 볼 수 있다. 아니면 존재 자체를 숨긴다. */
    fun get(
        memberId: Long,
        questionId: Long,
    ): ParentQuestionResDto

    fun listSent(memberId: Long): List<ParentQuestionResDto>

    fun listReceived(memberId: Long): List<ParentQuestionResDto>
}
