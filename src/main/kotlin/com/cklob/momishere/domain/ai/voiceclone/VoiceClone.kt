package com.cklob.momishere.domain.ai.voiceclone

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 성인 제공자가 별도 동의하고 등록한 음색. 회원당 하나다. 음성 샘플과 생년월일은 저장하지 않는다. */
@Entity
@Table(name = "voice_clone")
class VoiceClone(
    @Column(nullable = false, unique = true)
    val memberId: Long,
    @Column(nullable = false, length = 100)
    val providerVoiceId: String,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
