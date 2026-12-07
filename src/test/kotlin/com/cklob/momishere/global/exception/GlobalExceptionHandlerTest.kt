package com.cklob.momishere.global.exception

import org.springframework.core.MethodParameter
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.validation.FieldError
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.servlet.resource.NoResourceFoundException
import kotlin.test.Test
import kotlin.test.assertEquals

class GlobalExceptionHandlerTest {
    private val handler = GlobalExceptionHandler()

    @Test
    fun `ExpectedException은 지정한 상태 코드와 메시지로 응답한다`() {
        val response = handler.handleExpected(ExpectedException("회원을 찾을 수 없습니다.", HttpStatus.NOT_FOUND))

        assertEquals(HttpStatus.NOT_FOUND, response.statusCode)
        assertEquals(ErrorResDto(404, "회원을 찾을 수 없습니다."), response.body)
    }

    @Test
    fun `검증 실패는 400과 첫 필드 오류 메시지로 응답한다`() {
        val bindingResult = BeanPropertyBindingResult(Any(), "reqDto")
        bindingResult.addError(FieldError("reqDto", "name", "이름은 필수입니다."))
        val parameter = MethodParameter(Any::class.java.getMethod("equals", Any::class.java), 0)

        val response = handler.handleValidation(MethodArgumentNotValidException(parameter, bindingResult))

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
        assertEquals(ErrorResDto(400, "이름은 필수입니다."), response.body)
    }

    @Test
    fun `Spring이 상태 코드를 정한 예외는 그 상태 코드를 유지한다`() {
        val response = handler.handleUnexpected(NoResourceFoundException(HttpMethod.GET, "/unknown"))

        assertEquals(HttpStatus.NOT_FOUND, response.statusCode)
        assertEquals(404, response.body?.status)
    }

    @Test
    fun `예상하지 못한 예외는 내부 메시지를 숨기고 500으로 응답한다`() {
        val response = handler.handleUnexpected(IllegalStateException("db password=secret"))

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.statusCode)
        assertEquals(ErrorResDto(500, "서버 오류가 발생했습니다."), response.body)
    }
}
