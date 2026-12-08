package com.cklob.momishere.domain.ai.voice

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface VoiceTranscriptRepository : JpaRepository<VoiceTranscript, Long> {
    fun findTop100ByUserIdOrderByIdDesc(userId: Long): List<VoiceTranscript>

    fun findByIdAndUserId(
        id: Long,
        userId: Long,
    ): VoiceTranscript?

    @Modifying
    @Query("DELETE FROM VoiceTranscript t WHERE t.userId = :userId")
    fun deleteAllByUserId(userId: Long): Int
}
