package com.cklob.momishere.domain.connect

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectSupportTest {
    @Test
    fun `부모 초대를 수락한 사람이 부모가 된다`() {
        assertEquals(9L, parentMemberIdOnAccept(RelationType.PARENT, accepterId = 9L))
    }

    @Test
    fun `부모가 아닌 관계는 부모를 기록하지 않는다`() {
        assertEquals(null, parentMemberIdOnAccept(RelationType.FRIEND, accepterId = 9L))
    }

    @Test
    fun `상대가 부모로 기록된 연결만 상대가 부모다`() {
        fun conn(parentMemberId: Long?) =
            ConnectionResDto(
                id = 1,
                counterpartMemberId = 2,
                relationType = RelationType.PARENT,
                canShareDaily = true,
                parentMemberId = parentMemberId,
            )

        assertTrue(conn(parentMemberId = 2).isCounterpartParent())
        assertFalse(conn(parentMemberId = 1).isCounterpartParent())
    }

    @Test
    fun `초대 코드는 8자이고 헷갈리는 글자를 쓰지 않는다`() {
        val code = generateInviteCode()

        assertEquals(8, code.length)
        assertTrue(code.none { it in "01OIL" })
    }

    @Test
    fun `정규화한 쌍은 작은 id가 먼저 온다`() {
        assertEquals(3L to 7L, canonicalPair(7L, 3L))
        assertEquals(3L to 7L, canonicalPair(3L, 7L))
    }

    @Test
    fun `대기 중이고 만료되지 않았으면 쓸 수 있다`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")

        assertTrue(isInviteUsable(InviteStatus.PENDING, expiresAt = now.plusSeconds(1), now = now))
    }

    @Test
    fun `만료 시각이 지났으면 쓸 수 없다`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")

        assertFalse(isInviteUsable(InviteStatus.PENDING, expiresAt = now.minusSeconds(1), now = now))
    }

    @Test
    fun `이미 수락이나 거절한 초대는 쓸 수 없다`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")

        assertFalse(isInviteUsable(InviteStatus.ACCEPTED, expiresAt = now.plusSeconds(1), now = now))
        assertFalse(isInviteUsable(InviteStatus.REJECTED, expiresAt = now.plusSeconds(1), now = now))
    }
}
