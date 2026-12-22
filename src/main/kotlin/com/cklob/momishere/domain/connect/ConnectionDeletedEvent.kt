package com.cklob.momishere.domain.connect

/** 연결을 끊었을 때 같은 트랜잭션 안에서 발행한다. 두 사람 사이에 묶인 데이터를 지우는 쪽이 받는다. */
data class ConnectionDeletedEvent(
    val memberLowId: Long,
    val memberHighId: Long,
    val parentId: Long? = null,
    val childId: Long? = null,
)
