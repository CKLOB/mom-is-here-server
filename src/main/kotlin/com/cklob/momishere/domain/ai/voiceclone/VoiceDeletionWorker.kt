package com.cklob.momishere.domain.ai.voiceclone

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/**
 * 등록한 음색을 지운다. 직접 삭제·동의 철회·탈퇴는 자기 트랜잭션 안에서 [enqueue]를 부르고, 커밋한 뒤 트랜잭션 밖에서 [attempt]를 부른다.
 * 공급자(AI 서비스) 삭제가 실패해도 요청은 성공으로 끝나고 [retryDue]가 간격을 늘려 가며 지울 때까지 다시 시도한다.
 */
@Component
class VoiceDeletionWorker(
    private val voiceCloneRepository: VoiceCloneRepository,
    private val voiceDeletionRepository: VoiceDeletionRepository,
    private val aiVoiceCloneClient: AiVoiceCloneClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 음색 행을 지우고 삭제 대기 행을 남긴다. 이때부터 음색은 쓸 수 없다. 등록한 음색이 없으면 null이다. */
    @Transactional(propagation = Propagation.MANDATORY)
    fun enqueue(memberId: Long): VoiceDeletion? {
        // 저장 중인 등록이 있으면 끝난 뒤에 찾는다. 잠금은 커밋까지 이어져, 뒤에 온 등록은 철회·탈퇴한 상태를 보고 거절된다.
        voiceCloneRepository.lockByMemberId(memberId)
        val clone = voiceCloneRepository.findByMemberId(memberId) ?: return null
        voiceCloneRepository.delete(clone)
        return voiceDeletionRepository.save(VoiceDeletion(providerVoiceId = clone.providerVoiceId))
    }

    /** 공급자 음색을 한 번 지워 본다. 실패해도 던지지 않는다. 외부 호출이므로 트랜잭션 안에서 부르지 않는다. */
    fun attempt(deletion: VoiceDeletion) {
        try {
            aiVoiceCloneClient.deleteVoice(deletion.providerVoiceId)
            voiceDeletionRepository.delete(deletion)
        } catch (e: Exception) {
            postpone(deletion, e)
        }
    }

    // ponytail: 인스턴스 한 대에서 돈다고 본다. 여러 대면 같은 음색을 두 번 지울 수 있지만 공급자 삭제는 멱등이다.
    @Scheduled(fixedDelayString = "PT1M")
    fun retryDue() {
        voiceDeletionRepository.findTop20ByNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(Instant.now()).forEach(::attempt)
    }

    private fun postpone(
        deletion: VoiceDeletion,
        cause: Exception,
    ) {
        deletion.attempts += 1
        deletion.nextAttemptAt = Instant.now().plus(voiceDeletionRetryDelay(deletion.attempts))
        // 음색 ID는 로그에 남기지 않는다. 대기 행 ID로 찾는다.
        if (deletion.attempts >= ALERT_ATTEMPTS) {
            log.error("Voice deletion keeps failing id={} attempts={}", deletion.id, deletion.attempts, cause)
        } else {
            log.warn("Voice deletion failed, will retry id={} attempts={}", deletion.id, deletion.attempts, cause)
        }
        try {
            voiceDeletionRepository.save(deletion)
        } catch (e: Exception) {
            // 대기 행은 그대로 남아 있어 다음 주기에 다시 시도한다.
            log.warn("Failed to postpone voice deletion id={}", deletion.id, e)
        }
    }

    private companion object {
        // 약 30분 동안 다섯 번 실패하면 일시 장애가 아닌 것으로 본다.
        const val ALERT_ATTEMPTS = 5
    }
}
