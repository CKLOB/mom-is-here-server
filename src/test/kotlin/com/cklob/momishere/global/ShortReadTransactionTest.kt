package com.cklob.momishere.global

import com.cklob.momishere.domain.ai.clone.CloneInterviewAnswerRepository
import com.cklob.momishere.domain.ai.voiceclone.VoiceCloneRepository
import com.cklob.momishere.domain.ai.voiceclone.VoiceDeletionRepository
import com.cklob.momishere.domain.auth.oauth.OAuthAccountRepository
import com.cklob.momishere.domain.briefing.BriefingItemRepository
import com.cklob.momishere.domain.calendar.CalendarEventRepository
import com.cklob.momishere.domain.calendar.CalendarSyncSettingRepository
import com.cklob.momishere.domain.checkincall.CheckInCallRepository
import com.cklob.momishere.domain.checkincall.CheckInCallSettingRepository
import com.cklob.momishere.domain.connect.ConnectionRepository
import com.cklob.momishere.domain.notification.DeviceTokenRepository
import org.springframework.transaction.annotation.Transactional
import kotlin.test.Test
import kotlin.test.assertEquals

class ShortReadTransactionTest {
    // NOT_SUPPORTED 메서드에서 트랜잭션 없는 파생 쿼리를 부르면 EntityManager가 메서드 끝까지 커넥션을 쥔다.
    @Test
    fun `외부 호출 전에 쓰는 파생 쿼리는 자체 읽기 트랜잭션으로 커넥션을 바로 돌려준다`() {
        val queries =
            listOf(
                BriefingItemRepository::class.java to "findAllByMemberIdAndBriefingDate",
                VoiceCloneRepository::class.java to "findByMemberId",
                VoiceDeletionRepository::class.java to "findTop20ByNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc",
                CalendarSyncSettingRepository::class.java to "findByMemberId",
                CalendarEventRepository::class.java to "findAllByMemberIdAndStartAtBetween",
                ConnectionRepository::class.java to "findByMemberLowIdAndMemberHighId",
                CloneInterviewAnswerRepository::class.java to "findAllByCloneIdOrderByQuestionNoAsc",
                CheckInCallSettingRepository::class.java to "findAllByEnabledTrue",
                CheckInCallRepository::class.java to "existsByMemberIdAndScheduledDate",
                CheckInCallRepository::class.java to "findTopByMemberIdOrderByScheduledAtDesc",
                DeviceTokenRepository::class.java to "findAllByMemberIdAndPlatformIn",
                OAuthAccountRepository::class.java to "findByProviderAndSubject",
            )

        queries.forEach { (repository, name) ->
            val method = repository.declaredMethods.single { it.name == name }
            assertEquals(true, method.getAnnotation(Transactional::class.java)?.readOnly, "${repository.simpleName}.$name")
        }
    }
}
