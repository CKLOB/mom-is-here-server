package com.cklob.momishere.domain.auth

import java.time.Duration

/** 서버가 보관하는 refresh token. 원문이 아니라 해시([hashToken])로만 다룬다. */
interface RefreshTokenStore {
    /** [ttl]이 지나면 저절로 사라진다. */
    fun save(
        tokenHash: String,
        memberId: Long,
        ttl: Duration,
    )

    /**
     * 토큰을 꺼내면서 지우고 회원 ID를 돌려준다. 없거나 만료됐으면 null이다.
     * 같은 토큰으로 동시에 불러도 한 번만 회원 ID를 돌려준다.
     */
    fun consume(tokenHash: String): Long?

    fun deleteAllByMemberId(memberId: Long)
}
