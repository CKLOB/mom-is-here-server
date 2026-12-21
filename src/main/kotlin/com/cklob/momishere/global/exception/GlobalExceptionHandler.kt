package com.cklob.momishere.global.exception

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.validation.BindException
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException

@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(ExpectedException::class)
    fun handleExpected(e: ExpectedException): ResponseEntity<ErrorResDto> = respond(e.status, e.message)

    // MethodArgumentNotValidException(@RequestBody, @ModelAttribute)도 BindException이다.
    @ExceptionHandler(BindException::class)
    fun handleValidation(e: BindException): ResponseEntity<ErrorResDto> {
        val error = e.bindingResult.fieldErrors.firstOrNull()
        val message =
            when {
                error == null -> "요청 값이 올바르지 않습니다."
                // 형변환 실패의 기본 메시지에는 내부 타입 이름이 들어 있어 노출하지 않는다.
                error.isBindingFailure -> invalidFormat(error.field)
                else -> error.defaultMessage ?: "요청 값이 올바르지 않습니다."
            }
        return respond(HttpStatus.BAD_REQUEST, message)
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun handleTypeMismatch(e: MethodArgumentTypeMismatchException): ResponseEntity<ErrorResDto> =
        respond(HttpStatus.BAD_REQUEST, invalidFormat(e.name))

    // 파서 메시지에는 내부 구조가 드러나므로 일반 메시지로 응답한다.
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun handleNotReadable(e: HttpMessageNotReadableException): ResponseEntity<ErrorResDto> =
        respond(HttpStatus.BAD_REQUEST, "요청 본문의 형식이 올바르지 않습니다.")

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(e: Exception): ResponseEntity<ErrorResDto> {
        // Spring MVC 예외(404, 405 등)는 Spring이 정한 상태 코드를 유지한다.
        if (e is ErrorResponse) {
            return respond(e.statusCode, e.body.detail ?: e.statusCode.toString())
        }
        log.error("Unexpected exception", e)
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.")
    }

    private fun invalidFormat(field: String) = "$field 값의 형식이 올바르지 않습니다."

    private fun respond(
        status: HttpStatusCode,
        message: String,
    ): ResponseEntity<ErrorResDto> = ResponseEntity.status(status).body(ErrorResDto(status.value(), message))
}
