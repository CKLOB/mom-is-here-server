package com.cklob.momishere.domain.ai.voice

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 음성 질문을 텍스트로 바꾼 결과. 음성 파일 자체는 저장하지 않는다. */
@Entity
@Table(name = "voice_transcript")
class VoiceTranscript(
    @Column(nullable = false)
    val userId: Long,
    @Column(nullable = false, columnDefinition = "text")
    val text: String,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
)
