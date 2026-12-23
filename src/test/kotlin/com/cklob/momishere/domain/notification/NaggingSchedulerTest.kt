package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.pattern.ActivityPattern
import com.cklob.momishere.domain.pattern.ActivityPatternRepository
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test

class NaggingSchedulerTest {
    private val patternRepository = mock(ActivityPatternRepository::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val scheduler = NaggingScheduler(patternRepository, notificationService)

    @Test
    fun `한 회원의 잔소리가 실패해도 뒤 회원에게 계속 보낸다`() {
        val dueAt = Instant.now().minus(1, ChronoUnit.DAYS)
        given(patternRepository.findAllByNextDueAtLessThanEqualAndNotificationEnabledTrue(anyInstant())).willReturn(
            listOf(
                ActivityPattern(memberId = 1L, activityKey = "빨래", nextDueAt = dueAt),
                ActivityPattern(memberId = 2L, activityKey = "설거지", nextDueAt = dueAt),
            ),
        )
        willThrow(IllegalStateException("boom")).given(notificationService).sendNagging(1L, "빨래", 1)

        scheduler.sendDueNagging()

        verify(notificationService).sendNagging(2L, "설거지", 1)
    }

    private fun anyInstant(): Instant {
        any(Instant::class.java)
        return Instant.EPOCH
    }
}
