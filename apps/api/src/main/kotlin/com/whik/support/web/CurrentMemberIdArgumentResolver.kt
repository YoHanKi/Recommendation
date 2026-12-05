package com.whik.support.web

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.core.MethodParameter
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer

class CurrentMemberIdArgumentResolver : HandlerMethodArgumentResolver {
    override fun supportsParameter(parameter: MethodParameter): Boolean =
        parameter.hasParameterAnnotation(CurrentMemberId::class.java) &&
            (parameter.parameterType == Long::class.java || parameter.parameterType == java.lang.Long::class.java)

    override fun resolveArgument(
        parameter: MethodParameter,
        mavContainer: ModelAndViewContainer?,
        webRequest: NativeWebRequest,
        binderFactory: WebDataBinderFactory?,
    ): Long =
        webRequest.getHeader(HEADER)?.toLongOrNull()?.takeIf { it > 0 }
            ?: throw WhikException(ErrorCode.MEMBER_ID_HEADER_MISSING)

    companion object {
        const val HEADER = "X-Member-Id"
    }
}
