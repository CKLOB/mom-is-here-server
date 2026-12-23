package com.cklob.momishere.domain.ai.voiceclone

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional

interface VoiceCloneRepository : JpaRepository<VoiceClone, Long> {
    // 트랜잭션 밖(NOT_SUPPORTED)에서 불려도 조회가 끝나면 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
    fun findByMemberId(memberId: Long): VoiceClone?

    @Transactional(readOnly = true)
    fun existsByProviderVoiceId(providerVoiceId: String): Boolean

    /** 합성 횟수를 셀 때 같은 음색의 동시 요청을 줄 세운다(SELECT ... FOR UPDATE). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findLockedByMemberId(memberId: Long): VoiceClone?

    /** 트랜잭션이 끝날 때까지 같은 회원의 등록과 삭제(동의 철회 포함)를 줄 세운다. 등록 전에는 잠글 행이 없어 advisory lock을 쓴다. */
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended('voice-clone:' || :memberId, 0)) AS text)", nativeQuery = true)
    fun lockByMemberId(memberId: Long): String?
}
