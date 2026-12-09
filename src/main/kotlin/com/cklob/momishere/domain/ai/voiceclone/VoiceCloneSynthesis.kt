package com.cklob.momishere.domain.ai.voiceclone

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 등록한 음색(CLONED)으로 합성한 기록. 합성 횟수 제한을 센다. 본문은 남기지 않는다. */
@Entity
@Table(name = "voice_clone_synthesis")
class VoiceCloneSynthesis(
    @Column(nullable = false)
    val requesterId: Long,
    @Column(nullable = false)
    val ownerId: Long,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
