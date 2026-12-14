package com.cklob.momishere.domain.auth

import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Redis 저장소 (ADR 0014).
 * - `auth:refresh-token:{해시}` = 회원 ID (TTL = refresh token 만료 기간)
 * - `auth:member-refresh-tokens:{회원 ID}` = 그 회원의 토큰 해시 집합. 로그아웃·탈퇴 때 모두 지우는 데 쓴다.
 */
@Component
class RedisRefreshTokenStore(
    private val redis: StringRedisTemplate,
) : RefreshTokenStore {
    override fun save(
        tokenHash: String,
        memberId: Long,
        ttl: Duration,
    ) {
        val memberKey = memberKey(memberId)
        // 목록에 먼저 넣는다. 중간에 실패해도 목록에 없어서 로그아웃으로 못 지우는 토큰은 생기지 않는다.
        // ponytail: 쓰이지 않고 만료된 토큰의 해시는 목록에 남는다. 목록은 마지막 발급 후 TTL이 지나거나 로그아웃하면 지워진다.
        // 회원당 목록이 커지면 만료 시각을 점수로 둔 sorted set으로 바꾼다.
        redis.opsForSet().add(memberKey, tokenHash)
        redis.expire(memberKey, ttl)
        redis.opsForValue().set(tokenKey(tokenHash), memberId.toString(), ttl)
    }

    override fun consume(tokenHash: String): Long? {
        // GETDEL은 원자적이라 동시에 두 번 불러도 한쪽만 값을 받는다. (Redis 6.2 이상)
        val memberId = redis.opsForValue().getAndDelete(tokenKey(tokenHash))?.toLongOrNull() ?: return null
        redis.opsForSet().remove(memberKey(memberId), tokenHash)
        return memberId
    }

    override fun deleteAllByMemberId(memberId: Long) {
        val memberKey = memberKey(memberId)
        // ponytail: 목록을 읽은 직후 같은 회원에게 발급된 토큰은 남을 수 있다 (DB 때도 같았다).
        // 문제가 되면 Lua 스크립트 하나로 묶는다. 그 대신 Redis Cluster에서는 키 슬롯이 달라 쓸 수 없다.
        val tokenKeys =
            redis
                .opsForSet()
                .members(memberKey)
                .orEmpty()
                .map(::tokenKey)
        redis.delete(tokenKeys + memberKey)
    }

    private fun tokenKey(tokenHash: String) = "auth:refresh-token:$tokenHash"

    private fun memberKey(memberId: Long) = "auth:member-refresh-tokens:$memberId"
}
