package com.cklob.momishere.domain.ai.voiceclone

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface VoiceCloneSynthesisRepository : JpaRepository<VoiceCloneSynthesis, Long> {
    fun countByRequesterIdAndCreatedAtAfter(
        requesterId: Long,
        createdAtAfter: Instant,
    ): Long

    fun countByOwnerIdAndCreatedAtAfter(
        ownerId: Long,
        createdAtAfter: Instant,
    ): Long
}
