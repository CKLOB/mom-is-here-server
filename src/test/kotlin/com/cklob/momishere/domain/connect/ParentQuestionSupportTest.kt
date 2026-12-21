package com.cklob.momishere.domain.connect

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ParentQuestionSupportTest {
    private fun connection(
        counterpart: Long,
        relationType: RelationType,
        parentMemberId: Long? = if (relationType == RelationType.PARENT) counterpart else null,
    ) = ConnectionResDto(
        id = counterpart,
        counterpartMemberId = counterpart,
        relationType = relationType,
        canShareDaily = true,
        parentMemberId = parentMemberId,
    )

    @Test
    fun `부모는 자녀에게 질문할 수 없다`() {
        val e =
            assertFailsWith<ExpectedException> {
                requireAskable(parentMemberId = 2, connections = listOf(connection(2, RelationType.PARENT, parentMemberId = 1)))
            }
        assertEquals(HttpStatus.BAD_REQUEST, e.status)
    }

    @Test
    fun `부모로 연결된 사람에게는 질문할 수 있다`() {
        requireAskable(parentMemberId = 2, connections = listOf(connection(2, RelationType.PARENT)))
    }

    @Test
    fun `등록된 부모가 없으면 공통 가이드를 안내한다`() {
        val e =
            assertFailsWith<ExpectedException> {
                requireAskable(parentMemberId = 2, connections = listOf(connection(2, RelationType.FRIEND)))
            }
        assertEquals(HttpStatus.CONFLICT, e.status)
        assertTrue(e.message.contains("공통 가이드"))
    }

    @Test
    fun `부모가 아닌 사람에게는 질문할 수 없다`() {
        val e =
            assertFailsWith<ExpectedException> {
                requireAskable(
                    parentMemberId = 3,
                    connections = listOf(connection(2, RelationType.PARENT), connection(3, RelationType.FRIEND)),
                )
            }
        assertEquals(HttpStatus.BAD_REQUEST, e.status)
    }

    @Test
    fun `질문받은 부모는 아직 답하지 않은 질문에 답할 수 있다`() {
        requireAnswerable(memberId = 2, parentMemberId = 2, alreadyAnswered = false, stillConnected = true)
    }

    @Test
    fun `질문받은 부모가 아니면 질문이 없는 것처럼 보인다`() {
        val e =
            assertFailsWith<ExpectedException> {
                requireAnswerable(
                    memberId = 1,
                    parentMemberId = 2,
                    alreadyAnswered = false,
                    stillConnected = true,
                )
            }
        assertEquals(HttpStatus.NOT_FOUND, e.status)
    }

    @Test
    fun `이미 답한 질문에는 다시 답할 수 없다`() {
        val e =
            assertFailsWith<ExpectedException> {
                requireAnswerable(
                    memberId = 2,
                    parentMemberId = 2,
                    alreadyAnswered = true,
                    stillConnected = true,
                )
            }
        assertEquals(HttpStatus.CONFLICT, e.status)
    }

    @Test
    fun `연결이 끊긴 질문에는 답할 수 없다`() {
        val e =
            assertFailsWith<ExpectedException> {
                requireAnswerable(
                    memberId = 2,
                    parentMemberId = 2,
                    alreadyAnswered = false,
                    stillConnected = false,
                )
            }
        assertEquals(HttpStatus.CONFLICT, e.status)
    }

    @Test
    fun `질문을 가족 팁 제목으로 쓸 때 200자로 자른다`() {
        assertEquals("빨래 어떻게 해요?", familyTipTitle("  빨래 어떻게 해요?  "))
        assertEquals(200, familyTipTitle("가".repeat(300)).length)
    }
}
