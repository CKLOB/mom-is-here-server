package com.cklob.momishere.domain.knowhow

import org.springframework.data.jpa.domain.Specification

const val MAX_KEYWORDS = 10

private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

// ponytail: 공백 분리 키워드 검색이다. 조사가 붙은 단어는 맞지 않는다. 품질이 모자라면 형태소 분석이나 pgvector로 바꾼다.
fun extractKeywords(question: String): List<String> =
    question
        .lowercase()
        .split(NON_WORD)
        .filter { it.length >= 2 }
        .distinct()
        .take(MAX_KEYWORDS)

fun likePattern(keyword: String): String {
    val escaped =
        keyword
            .lowercase()
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
    return "%$escaped%"
}

/** 분류가 같고, 키워드 중 하나라도 제목이나 본문에 들어 있는 문서. 조건이 없으면 전체다. */
fun knowledgeMatching(
    category: KnowledgeCategory?,
    keywords: List<String>,
): Specification<KnowledgeDocument> =
    Specification { root, _, cb ->
        val predicates = mutableListOf<jakarta.persistence.criteria.Predicate>()
        category?.let { predicates += cb.equal(root.get<KnowledgeCategory>("category"), it) }
        if (keywords.isNotEmpty()) {
            val title = cb.lower(root.get("title"))
            val body = cb.lower(root.get("body"))
            predicates +=
                cb.or(
                    *keywords
                        .flatMap { listOf(cb.like(title, likePattern(it), '\\'), cb.like(body, likePattern(it), '\\')) }
                        .toTypedArray(),
                )
        }
        cb.and(*predicates.toTypedArray())
    }

/** 제목에 든 키워드는 2점, 본문에 든 키워드는 1점. 0점은 뺀다. 같은 점수는 입력 순서를 지킨다. */
fun rankByKeywordHits(
    documents: List<KnowledgeDocument>,
    keywords: List<String>,
): List<KnowledgeDocument> =
    documents
        .map { doc ->
            doc to
                keywords.sumOf { k ->
                    (if (doc.title.contains(k, ignoreCase = true)) 2 else 0) +
                        (if (doc.body.contains(k, ignoreCase = true)) 1 else 0)
                }
        }.filter { it.second > 0 }
        .sortedByDescending { it.second }
        .map { it.first }
