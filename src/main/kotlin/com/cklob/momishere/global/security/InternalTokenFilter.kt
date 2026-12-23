package com.cklob.momishere.global.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter
import java.security.MessageDigest

/** 서비스 사이의 비밀값을 Bearer로 받는다. [token]이 비어 있으면 아무것도 통과시키지 않는다. */
class InternalTokenFilter(
    private val token: String,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val given = request.getHeader("Authorization")?.takeIf { it.startsWith(BEARER_PREFIX) }?.removePrefix(BEARER_PREFIX)
        // 앞에서 몇 글자가 맞았는지 응답 시간으로 드러나지 않게 비교한다.
        if (given != null && token.isNotBlank() && MessageDigest.isEqual(given.toByteArray(), token.toByteArray())) {
            SecurityContextHolder.getContext().authentication =
                UsernamePasswordAuthenticationToken("internal", null, emptyList())
        }
        filterChain.doFilter(request, response)
    }
}
