package com.whik.support.web

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException

/**
 * 예외를 HTTP 응답으로 바꾸는 유일한 곳.
 *
 * 형식 오류 응답에는 어떤 필드가 틀렸는지만 담고 입력값은 담지 않는다 (개인정보가 섞여 있을 수 있다).
 */
@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(WhikException::class)
    fun handle(e: WhikException): ResponseEntity<ErrorResponse> {
        val code = e.errorCode
        if (code.status.is5xxServerError) log.warn("{}", e.message) else log.debug("{}", e.message)
        return ResponseEntity.status(code.status).body(ErrorResponse(code.name, code.message))
    }

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handle(e: MethodArgumentNotValidException): ResponseEntity<ErrorResponse> {
        val fields = e.bindingResult.fieldErrors.map { it.field }.distinct().sorted()
        return invalid("잘못된 필드: ${fields.joinToString()}")
    }

    @ExceptionHandler(
        HttpMessageNotReadableException::class,
        MissingServletRequestParameterException::class,
        MethodArgumentTypeMismatchException::class,
        HandlerMethodValidationException::class,
    )
    fun handleMalformed(e: Exception): ResponseEntity<ErrorResponse> = invalid(ErrorCode.INVALID_REQUEST.message)

    private fun invalid(message: String): ResponseEntity<ErrorResponse> =
        ResponseEntity.status(ErrorCode.INVALID_REQUEST.status).body(ErrorResponse(ErrorCode.INVALID_REQUEST.name, message))
}
