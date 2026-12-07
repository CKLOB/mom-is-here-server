package com.cklob.momishere.global.exception

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ResponseEntity
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(ExpectedException::class)
    fun handleExpected(e: ExpectedException): ResponseEntity<ErrorResDto> = respond(e.status, e.message)

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(e: MethodArgumentNotValidException): ResponseEntity<ErrorResDto> {
        val message =
            e.bindingResult.fieldErrors
                .firstOrNull()
                ?.defaultMessage ?: "요청 값이 올바르지 않습니다."
        return respond(HttpStatus.BAD_REQUEST, message)
    }

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(e: Exception): ResponseEntity<ErrorResDto> {
        // Spring MVC 예외(404, 405 등)는 Spring이 정한 상태 코드를 유지한다.
        if (e is ErrorResponse) {
            return respond(e.statusCode, e.body.detail ?: e.statusCode.toString())
        }
        log.error("Unexpected exception", e)
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.")
    }

    private fun respond(
        status: HttpStatusCode,
        message: String,
    ): ResponseEntity<ErrorResDto> = ResponseEntity.status(status).body(ErrorResDto(status.value(), message))
}
