package com.cklob.momishere.global.exception

import org.springframework.core.MethodParameter
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.mock.http.MockHttpInputMessage
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.validation.FieldError
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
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
    fun `형변환 실패는 내부 타입 이름 없이 필드 형식 오류로 응답한다`() {
        val bindingResult = BeanPropertyBindingResult(Any(), "reqDto")
        bindingResult.addError(
            FieldError(
                "reqDto",
                "category",
                "FOO",
                true,
                arrayOf("typeMismatch"),
                null,
                "Failed to convert property value of type 'java.lang.String' to required type 'com.example.Category'",
            ),
        )
        val parameter = MethodParameter(Any::class.java.getMethod("equals", Any::class.java), 0)

        val response = handler.handleValidation(MethodArgumentNotValidException(parameter, bindingResult))

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
        assertEquals(ErrorResDto(400, "category 값의 형식이 올바르지 않습니다."), response.body)
    }

    @Test
    fun `경로나 쿼리 파라미터 형변환 실패는 400과 형식 오류 메시지로 응답한다`() {
        val parameter = MethodParameter(Any::class.java.getMethod("equals", Any::class.java), 0)
        val exception = MethodArgumentTypeMismatchException("abc", Long::class.java, "id", parameter, NumberFormatException())

        val response = handler.handleTypeMismatch(exception)

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
        assertEquals(ErrorResDto(400, "id 값의 형식이 올바르지 않습니다."), response.body)
    }

    @Test
    fun `읽을 수 없는 요청 본문은 파서 정보 없이 400으로 응답한다`() {
        val exception =
            HttpMessageNotReadableException(
                "JSON parse error: Unexpected character ('}' (code 125))",
                MockHttpInputMessage(ByteArray(0)),
            )

        val response = handler.handleNotReadable(exception)

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
        assertEquals(ErrorResDto(400, "요청 본문의 형식이 올바르지 않습니다."), response.body)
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
