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

@Entity
@Table(name = "connection_invite")
class ConnectionInvite(
    @Column(nullable = false)
    val inviterId: Long,
    @Column(nullable = false, unique = true, length = 12)
    val code: String,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    val relationType: RelationType,
    @Column(nullable = false)
    val expiresAt: Instant,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var status: InviteStatus = InviteStatus.PENDING,
    @Column
    var respondedByMemberId: Long? = null,
    @Column
    var respondedAt: Instant? = null,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
