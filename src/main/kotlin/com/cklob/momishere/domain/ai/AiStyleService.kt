package com.cklob.momishere.domain.ai

interface AiStyleService {
    /** 설정이 없으면 [AiStyle.DEFAULT]를 돌려준다. */
    fun get(reqDto: GetAiStyleReqDto): AiStyleResDto

    fun update(reqDto: UpdateAiStyleReqDto): AiStyleResDto

    /** 사용자 스타일의 말투 지시문. AI 답변을 만드는 쪽이 프롬프트에 넣는다. */
    fun getPromptInstruction(reqDto: GetAiStyleReqDto): String
}
