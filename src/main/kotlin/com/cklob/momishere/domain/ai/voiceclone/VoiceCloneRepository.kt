package com.cklob.momishere.domain.ai.voiceclone

import org.springframework.data.jpa.repository.JpaRepository

interface VoiceCloneRepository : JpaRepository<VoiceClone, Long> {
    fun findByMemberId(memberId: Long): VoiceClone?
}
