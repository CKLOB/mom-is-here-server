package com.cklob.momishere.domain.auth

import org.mockito.BDDMockito.given
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.data.redis.core.SetOperations
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RedisRefreshTokenStoreTest {
    private val redis = mock(StringRedisTemplate::class.java)

    @Suppress("UNCHECKED_CAST")
    private val values = mock(ValueOperations::class.java) as ValueOperations<String, String>

    @Suppress("UNCHECKED_CAST")
    private val sets = mock(SetOperations::class.java) as SetOperations<String, String>
    private val store = RedisRefreshTokenStore(redis)
    private val ttl = Duration.ofDays(14)

    init {
        given(redis.opsForValue()).willReturn(values)
        given(redis.opsForSet()).willReturn(sets)
    }

    @Test
    fun `저장하면 회원별 목록에 먼저 넣고 토큰 키에 회원 ID를 TTL과 함께 쓴다`() {
        store.save("hash-1", 7L, ttl)

        val order = inOrder(sets, redis, values)
        order.verify(sets).add("auth:member-refresh-tokens:7", "hash-1")
        order.verify(redis).expire("auth:member-refresh-tokens:7", ttl)
        order.verify(values).set("auth:refresh-token:hash-1", "7", ttl)
    }

    @Test
    fun `꺼내면 GETDEL로 한 번만 회원 ID를 주고 회원별 목록에서도 지운다`() {
        given(values.getAndDelete("auth:refresh-token:hash-1")).willReturn("7")

        assertEquals(7L, store.consume("hash-1"))

        verify(sets).remove("auth:member-refresh-tokens:7", "hash-1")
    }

    @Test
    fun `없는 토큰을 꺼내면 null이다`() {
        assertNull(store.consume("missing"))

        verify(redis, never()).opsForSet()
    }

    @Test
    fun `회원의 토큰을 모두 지우면 목록에 있는 토큰 키와 목록을 함께 지운다`() {
        given(sets.members("auth:member-refresh-tokens:7")).willReturn(setOf("hash-1", "hash-2"))

        store.deleteAllByMemberId(7L)

        verify(redis).delete(
            listOf("auth:refresh-token:hash-1", "auth:refresh-token:hash-2", "auth:member-refresh-tokens:7"),
        )
    }
}
