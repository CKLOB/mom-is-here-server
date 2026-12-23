package com.cklob.momishere.domain.ai.memory

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface AiMemoryRepository : JpaRepository<AiMemory, Long> {
    /** 회원이 지운 것까지 모두. */
    fun findAllByMemberId(memberId: Long): List<AiMemory>

    fun findAllByMemberIdAndContentIsNotNullOrderByCreatedAtDescIdDesc(memberId: Long): List<AiMemory>

    @Modifying
    @Query("UPDATE AiMemory m SET m.content = NULL WHERE m.id = :id AND m.memberId = :memberId AND m.content IS NOT NULL")
    fun forget(
        id: Long,
        memberId: Long,
    ): Int

    @Modifying
    @Query("UPDATE AiMemory m SET m.content = NULL WHERE m.memberId = :memberId AND m.content IS NOT NULL")
    fun forgetAll(memberId: Long): Int

    /** 지금 기억하는 것만 지운다. 회원이 지운 것의 해시는 남긴다. */
    @Modifying
    @Query("DELETE FROM AiMemory m WHERE m.memberId = :memberId AND m.content IS NOT NULL")
    fun deleteRemembered(memberId: Long): Int

    /** 트랜잭션이 끝날 때까지 같은 회원의 저장, 삭제, 동의 철회를 줄 세운다. */
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended('ai-memory:' || :memberId, 0)) AS text)", nativeQuery = true)
    fun lockByMemberId(memberId: Long): String?
}
