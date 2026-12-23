package com.cklob.momishere.global.security

import com.cklob.momishere.domain.auth.MemberRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter

private val PUBLIC_PATHS =
    arrayOf(
        "/v1/auth/**",
        "/v1/knowledge-documents/**",
        "/.well-known/apple-app-site-association",
        "/.well-known/assetlinks.json",
        "/invite/*",
        "/actuator/health",
        "/swagger-ui/**",
        "/v3/api-docs/**",
    )

@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtProvider: JwtProvider,
    private val memberRepository: MemberRepository,
    @Value("\${ai.actions.token:}") private val internalToken: String,
) {
    /** AI 서비스만 부르는 경로. 회원의 토큰은 받지 않는다. 운영에서는 Caddy가 밖에서 오는 요청을 먼저 막는다. */
    @Bean
    @Order(1)
    fun internalSecurityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .securityMatcher("/internal/**")
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests { it.anyRequest().authenticated() }
            .exceptionHandling { it.authenticationEntryPoint(HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)) }
            .addFilterBefore(InternalTokenFilter(internalToken), UsernamePasswordAuthenticationFilter::class.java)
        return http.build()
    }

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                it.requestMatchers(*PUBLIC_PATHS).permitAll()
                it.anyRequest().authenticated()
            }.exceptionHandling { it.authenticationEntryPoint(HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)) }
            .addFilterBefore(
                JwtAuthenticationFilter(jwtProvider, memberRepository),
                UsernamePasswordAuthenticationFilter::class.java,
            )
        return http.build()
    }
}
