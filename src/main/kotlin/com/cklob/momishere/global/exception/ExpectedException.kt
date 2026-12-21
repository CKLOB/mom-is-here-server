package com.cklob.momishere.global.exception

import org.springframework.http.HttpStatus

class ExpectedException(
    override val message: String,
    val status: HttpStatus,
) : RuntimeException(message)
