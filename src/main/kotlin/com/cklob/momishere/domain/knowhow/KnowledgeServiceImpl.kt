package com.cklob.momishere.domain.knowhow

import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// ponytail: 키워드 후보를 최신순으로 이만큼만 가져와 메모리에서 점수를 매긴다. 문서가 많아지면 DB 쪽 순위 검색으로 바꾼다.
private const val GROUNDING_CANDIDATE_LIMIT = 50

private val LATEST_FIRST = Sort.by(Sort.Order.desc("lastVerifiedAt"), Sort.Order.desc("id"))

@Service
@Transactional(readOnly = true)
class KnowledgeServiceImpl(
    private val knowledgeDocumentRepository: KnowledgeDocumentRepository,
) : KnowledgeService {
    override fun query(reqDto: QueryKnowledgeReqDto): Page<KnowledgeResDto> {
        val keywords = listOfNotNull(reqDto.keyword?.trim()?.takeIf { it.isNotEmpty() })
        return knowledgeDocumentRepository
            .findAll(knowledgeMatching(reqDto.category, keywords), PageRequest.of(reqDto.page, reqDto.size, LATEST_FIRST))
            .map { it.toResDto() }
    }

    override fun findGrounding(reqDto: FindKnowledgeGroundingReqDto): List<KnowledgeResDto> {
        val keywords = extractKeywords(reqDto.question)
        if (keywords.isEmpty()) return emptyList()
        val candidates =
            knowledgeDocumentRepository
                .findAll(knowledgeMatching(reqDto.category, keywords), PageRequest.of(0, GROUNDING_CANDIDATE_LIMIT, LATEST_FIRST))
                .content
        return rankByKeywordHits(candidates, keywords).take(reqDto.limit).map { it.toResDto() }
    }
}
