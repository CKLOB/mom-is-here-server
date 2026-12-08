package com.cklob.momishere.domain.knowhow.tip

enum class TipReviewStatus(
    val label: String,
) {
    PENDING("검토 전"),
    PUBLISHED("게시"),
    HIDDEN("숨김"),
}
