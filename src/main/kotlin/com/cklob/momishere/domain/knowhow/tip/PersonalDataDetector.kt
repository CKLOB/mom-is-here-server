package com.cklob.momishere.domain.knowhow.tip

// ponytail: 국내 전화번호와 이메일 형태만 정규식으로 막는다. 주소·실명·주민번호는 못 찾는다. 신고와 운영자 검토가 나머지를 거른다.
private val PHONE = Regex("""(?<!\d)(?:\+82[ .-]?|0)(?:1[016789]|2|[3-6][1-5])[ .-]?\d{3,4}[ .-]?\d{4}(?!\d)""")
private val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

fun containsPersonalData(text: String): Boolean = PHONE.containsMatchIn(text) || EMAIL.containsMatchIn(text)
