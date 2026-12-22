package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.http.HttpStatus
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoiceDeletionWorkerTest {
    private val voiceDeletionRepository = mock(VoiceDeletionRepository::class.java)
    private val aiVoiceCloneClient = mock(AiVoiceCloneClient::class.java)
    private val worker = VoiceDeletionWorker(mock(VoiceCloneRepository::class.java), voiceDeletionRepository, aiVoiceCloneClient)

    @Test
    fun `한 음색의 삭제가 실패해도 다음 음색을 지우고 실패한 행만 뒤로 미룬다`() {
        val failing = VoiceDeletion(providerVoiceId = "bad", attempts = 2, id = 1L)
        val ok = VoiceDeletion(providerVoiceId = "good", id = 2L)
        given(
            voiceDeletionRepository.findTop20ByNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(anyInstant()),
        ).willReturn(listOf(failing, ok))
        willThrow(ExpectedException("AI 서비스 오류", HttpStatus.SERVICE_UNAVAILABLE)).given(aiVoiceCloneClient).deleteVoice("bad")
        // 미루는 저장까지 실패해도 다음 음색으로 넘어간다.
        given(voiceDeletionRepository.save(failing)).willThrow(IllegalStateException("db down"))
        val before = Instant.now()

        worker.retryDue()

        assertEquals(3, failing.attempts)
        assertTrue(failing.nextAttemptAt >= before.plus(Duration.ofMinutes(8)))
        verify(voiceDeletionRepository).save(failing)
        verify(voiceDeletionRepository, never()).delete(failing)
        verify(voiceDeletionRepository).delete(ok)
    }

    @Test
    fun `재시도 간격은 1분에서 두 배씩 늘고 256분을 넘지 않는다`() {
        assertEquals(listOf(1L, 2L, 4L, 256L, 256L), listOf(0, 1, 2, 8, 1000).map { voiceDeletionRetryDelay(it).toMinutes() })
    }

    @Test
    fun `새 대기 행은 요청이 직접 시도하는 동안 스케줄러가 잡지 않게 1분 뒤부터 대상이다`() {
        val before = Instant.now()

        assertTrue(VoiceDeletion(providerVoiceId = "v").nextAttemptAt >= before.plus(Duration.ofMinutes(1)))
    }

    private fun anyInstant(): Instant {
        any(Instant::class.java)
        return Instant.EPOCH
    }
}
