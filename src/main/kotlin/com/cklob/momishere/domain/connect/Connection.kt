package com.cklob.momishere.domain.connect

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** memberLowId < memberHighId로 정규화한 상호 수락 연결. */
@Entity
@Table(name = "connection")
class Connection(
    @Column(nullable = false)
    val memberLowId: Long,
    @Column(nullable = false)
    val memberHighId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val relationType: RelationType,
    /** PARENT 연결에서 부모 쪽 회원. 다른 관계는 null이다. */
    @Column
    val parentMemberId: Long? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    @Column(nullable = false)
    private var lowCanShareDaily: Boolean = true

    @Column(nullable = false)
    private var highCanShareDaily: Boolean = true

    /** 두 사람 값으로 나누기 전의 칼럼. 읽지 않는다. 이전 버전으로 되돌려도 꺼 둔 공유가 켜지지 않게 둘 다 켰을 때만 true로 맞춘다. */
    @Column(nullable = false)
    var canShareDaily: Boolean = true
        protected set

    /** memberId가 상대에게 자기 일상을 공유하는지. */
    fun sharesDaily(memberId: Long): Boolean = if (memberId == memberLowId) lowCanShareDaily else highCanShareDaily

    fun changeSharesDaily(
        memberId: Long,
        share: Boolean,
    ) {
        if (memberId == memberLowId) lowCanShareDaily = share else highCanShareDaily = share
        canShareDaily = lowCanShareDaily && highCanShareDaily
    }
}
