package com.cklob.momishere.domain.ai.voiceclone

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

interface VoiceDeletionRepository : JpaRepository<VoiceDeletion, Long> {
    @Transactional(readOnly = true)
    fun existsByProviderVoiceId(providerVoiceId: String): Boolean

    // 조회가 끝나면 외부 호출 전에 커넥션을 돌려준다. 파생 쿼리에는 기본 트랜잭션이 없다.
    @Transactional(readOnly = true)
    fun findTop20ByNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(now: Instant): List<VoiceDeletion>
}
