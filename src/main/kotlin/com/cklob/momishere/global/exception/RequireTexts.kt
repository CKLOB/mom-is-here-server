package com.cklob.momishere.global.exception

import org.springframework.http.HttpStatus

/**
 * 요청 목록의 원소가 비었거나 너무 길면 400을 던진다.
 * 코틀린은 `List<@Size String>`의 원소 제약을 바이트코드에 남기지 않아 검증되지 않고, JSON의 null 원소도 그대로 들어온다.
 */
fun requireTexts(
    field: String,
    values: List<String?>,
    maxLength: Int,
    allowBlank: Boolean = false,
) {
    if (values.any { it == null || it.length > maxLength || (!allowBlank && it.isBlank()) }) {
        throw ExpectedException("${field}에 비어 있거나 ${maxLength}자를 넘는 값이 있습니다.", HttpStatus.BAD_REQUEST)
    }
}
