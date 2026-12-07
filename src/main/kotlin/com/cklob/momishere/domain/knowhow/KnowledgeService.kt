package com.cklob.momishere.domain.knowhow

import org.springframework.data.domain.Page

interface KnowledgeService {
    fun query(reqDto: QueryKnowledgeReqDto): Page<KnowledgeResDto>

    /** AI 답변 근거로 쓸 문서를 관련도 순으로 돌려준다. 각 문서에 출처와 확인 날짜가 있다. */
    fun findGrounding(reqDto: FindKnowledgeGroundingReqDto): List<KnowledgeResDto>
}
