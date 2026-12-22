package com.cklob.momishere.domain.auth

/** 회원이 선택한 앱·AI·푸시 언어. */
enum class MemberLanguage(
    val code: String,
) {
    KO("ko"),
    EN("en"),
    JA("ja"),
}
