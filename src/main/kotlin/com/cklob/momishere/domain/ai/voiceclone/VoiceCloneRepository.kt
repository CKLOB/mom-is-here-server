package com.cklob.momishere.domain.ai.voiceclone

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock

interface VoiceCloneRepository : JpaRepository<VoiceClone, Long> {
    fun findByMemberId(memberId: Long): VoiceClone?

    /** 합성 횟수를 셀 때 같은 음색의 동시 요청을 줄 세운다(SELECT ... FOR UPDATE). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedByMemberId(memberId: Long): VoiceClone?
}
