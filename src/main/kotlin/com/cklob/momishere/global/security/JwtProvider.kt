package com.cklob.momishere.global.security

import io.jsonwebtoken.JwtException
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.Date

@Component
class JwtProvider(
    private val jwtProperties: JwtProperties,
) {
    private val key = Keys.hmacShaKeyFor(jwtProperties.secret.toByteArray())

    fun createAccessToken(memberId: Long): String {
        val now = Instant.now()
        val expiry = now.plusSeconds(jwtProperties.accessTokenExpirationMinutes * 60)
        return Jwts
            .builder()
            .subject(memberId.toString())
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiry))
            .signWith(key)
            .compact()
    }

    /** 서명·만료가 올바르지 않으면 null을 돌려준다. */
    fun parseMemberId(accessToken: String): Long? =
        try {
            Jwts
                .parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(accessToken)
                .payload
                .subject
                .toLong()
        } catch (e: JwtException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
}
