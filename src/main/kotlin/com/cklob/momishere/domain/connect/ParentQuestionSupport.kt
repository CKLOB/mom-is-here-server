package com.cklob.momishere.domain.connect

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus

private const val FAMILY_TIP_TITLE_MAX = 200

/** 자녀만 부모(PARENT)로 연결된 사람에게 질문할 수 있다. 부모가 아무도 없으면 공통 가이드를 쓰도록 안내한다. */
fun requireAskable(
    parentMemberId: Long,
    connections: List<ConnectionResDto>,
) {
    if (connections.any {
            it.counterpartMemberId == parentMemberId && it.relationType == RelationType.PARENT && !it.isCounterpartParent()
        }
    ) {
        throw ExpectedException("자녀에게는 부모 질문을 보낼 수 없습니다.", HttpStatus.BAD_REQUEST)
    }
    val parentIds = connections.filter { it.isCounterpartParent() }.map { it.counterpartMemberId }
    if (parentIds.isEmpty()) {
        throw ExpectedException("등록된 부모가 없습니다. AI 엄빠의 공통 가이드를 참고해 주세요.", HttpStatus.CONFLICT)
    }
    if (parentMemberId !in parentIds) {
        throw ExpectedException("부모로 연결된 사람에게만 질문할 수 있습니다.", HttpStatus.BAD_REQUEST)
    }
}

/** 질문받은 부모만, 연결이 이어져 있을 때 한 번만 답할 수 있다. 다른 사람에게는 질문이 없는 것처럼 보인다. */
fun requireAnswerable(
    memberId: Long,
    parentMemberId: Long,
    alreadyAnswered: Boolean,
    stillConnected: Boolean,
) {
    if (memberId != parentMemberId) {
        throw ExpectedException("존재하지 않는 질문입니다.", HttpStatus.NOT_FOUND)
    }
    if (alreadyAnswered) {
        throw ExpectedException("이미 답한 질문입니다.", HttpStatus.CONFLICT)
    }
    if (!stillConnected) {
        throw ExpectedException("연결이 끊긴 사람의 질문에는 답할 수 없습니다.", HttpStatus.CONFLICT)
    }
}

fun familyTipTitle(question: String): String = question.trim().take(FAMILY_TIP_TITLE_MAX)
