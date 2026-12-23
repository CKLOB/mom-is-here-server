package com.cklob.momishere.domain.checkincall

import com.cklob.momishere.domain.ai.clone.CloneResDto
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.CloneStatus
import com.cklob.momishere.domain.ai.clone.ListClonesReqDto
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.notification.DeviceToken
import com.cklob.momishere.domain.notification.DeviceTokenRepository
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.Platform
import com.cklob.momishere.domain.notification.PushSender
import com.cklob.momishere.domain.notification.VoipPushSender
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willAnswer
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyMap
import org.mockito.Mockito.anyString
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CheckInCallServiceImplTest {
    private val settingRepository = mock(CheckInCallSettingRepository::class.java)
    private val checkInCallRepository = mock(CheckInCallRepository::class.java)
    private val deviceTokenRepository = mock(DeviceTokenRepository::class.java)
    private val pushSender = mock(PushSender::class.java)
    private val voipPushSender = mock(VoipPushSender::class.java)
    private val cloneService = mock(CloneService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }
    private val notificationService = mock(NotificationService::class.java)
    private val properties = CheckInCallProperties(ringTimeoutSeconds = 60L, lateAcceptSeconds = 300L, testMemberIds = setOf(1L))
    private val transactionManager = InMemoryTransactionManager()

    private val service =
        transactionalProxy<CheckInCallService>(
            CheckInCallServiceImpl(
                settingRepository = settingRepository,
                checkInCallRepository = checkInCallRepository,
                deviceTokenRepository = deviceTokenRepository,
                pushSender = pushSender,
                voipPushSender = voipPushSender,
                cloneService = cloneService,
                memberService = memberService,
                notificationService = notificationService,
                properties = properties,
                transactionTemplate = TransactionTemplate(transactionManager),
            ),
            transactionManager,
        )

    private val zoneId = ZoneId.of("Asia/Seoul")

    @Test
    fun `설정이 없으면 꺼짐 상태의 기본값을 반환한다`() {
        given(settingRepository.findByMemberId(1L)).willReturn(null)

        val res = service.getSetting(1L)

        assertFalse(res.enabled)
        assertEquals(CheckInCallFrequency.DAILY, res.frequency)
        assertEquals(CheckInCallSetting.DEFAULT_WINDOW_START, res.preferredWindowStart)
        assertEquals(CheckInCallSetting.DEFAULT_WINDOW_END, res.preferredWindowEnd)
    }

    @Test
    fun `설정 행이 없는 회원이 처음 저장하면 upsert로 행을 만든 뒤 값을 채운다`() {
        val createdRow = CheckInCallSetting(memberId = 1L, id = 10L)
        given(settingRepository.findByMemberId(1L)).willReturn(null, createdRow)
        given(settingRepository.save(createdRow)).willReturn(createdRow)
        val reqDto =
            UpdateCheckInCallSettingReqDto(
                enabled = true,
                frequency = CheckInCallFrequency.WEEKLY,
                preferredWindowStart = LocalTime.of(9, 0),
                preferredWindowEnd = LocalTime.of(18, 0),
            )

        val res = service.updateSetting(1L, reqDto)

        verify(settingRepository).insertDefaultIfAbsent(1L)
        assertTrue(res.enabled)
        assertEquals(CheckInCallFrequency.WEEKLY, res.frequency)
    }

    @Test
    fun `설정 행이 이미 있으면 upsert 없이 그대로 갱신한다`() {
        val existing = CheckInCallSetting(memberId = 1L, id = 10L)
        given(settingRepository.findByMemberId(1L)).willReturn(existing)
        given(settingRepository.save(existing)).willReturn(existing)
        val reqDto =
            UpdateCheckInCallSettingReqDto(
                enabled = true,
                frequency = CheckInCallFrequency.DAILY,
                preferredWindowStart = LocalTime.of(9, 0),
                preferredWindowEnd = LocalTime.of(18, 0),
            )

        service.updateSetting(1L, reqDto)

        verify(settingRepository, never()).insertDefaultIfAbsent(anyLong())
    }

    @Test
    fun `예정 시각이 도래한 회원에게 iOS VoIP와 Android 데이터 푸시를 발송하고 활성 클론의 호칭을 쓴다`() {
        val date = LocalDate.of(2026, 12, 21)
        val setting =
            CheckInCallSetting(
                memberId = 1L,
                enabled = true,
                frequency = CheckInCallFrequency.DAILY,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(20, 0),
            )
        val target = scheduledTimeFor(1L, date, setting.preferredWindowStart, setting.preferredWindowEnd)
        val now = LocalDateTime.of(date, target).atZone(zoneId).toInstant()

        given(settingRepository.findAllByEnabledTrue()).willReturn(listOf(setting))
        given(checkInCallRepository.existsByMemberIdAndScheduledDate(1L, date)).willReturn(false)
        given(checkInCallRepository.findTopByMemberIdOrderByScheduledAtDesc(1L)).willReturn(null)
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(1L, listOf(Platform.IOS_VOIP, Platform.ANDROID)),
        ).willReturn(
            listOf(
                DeviceToken(memberId = 1L, token = "voip-tok", platform = Platform.IOS_VOIP),
                DeviceToken(memberId = 1L, token = "fcm-tok", platform = Platform.ANDROID),
            ),
        )
        given(checkInCallRepository.save(anyCheckInCall())).willAnswer { invocation ->
            val entity = invocation.getArgument<CheckInCall>(0)
            CheckInCall(
                memberId = entity.memberId,
                scheduledDate = entity.scheduledDate,
                scheduledAt = entity.scheduledAt,
                status = entity.status,
                id = 55L,
            )
        }
        given(cloneService.list(ListClonesReqDto(1L))).willReturn(
            listOf(
                CloneResDto(
                    id = 10L,
                    childMemberId = 1L,
                    parentMemberId = 2L,
                    parentLabel = ParentLabel.DAD,
                    status = CloneStatus.ACTIVE,
                    createdAt = now,
                    updatedAt = now,
                ),
            ),
        )

        val count = service.dispatchDueCheckInCalls(Clock.fixed(now, zoneId))

        assertEquals(1, count)
        val expectedPayload = mapOf("type" to "CHECK_IN_CALL", "checkInCallId" to "55", "callerName" to "아빠")
        verify(voipPushSender).sendVoip("voip-tok", expectedPayload, now.epochSecond + 60L)
        verify(pushSender).sendData("fcm-tok", Platform.ANDROID, expectedPayload, 60L)
    }

    @Test
    fun `클론 정보가 없으면 기본 발신자 이름으로 엄마를 사용한다`() {
        val date = LocalDate.of(2026, 12, 21)
        val setting =
            CheckInCallSetting(
                memberId = 2L,
                enabled = true,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(20, 0),
            )
        val target = scheduledTimeFor(2L, date, setting.preferredWindowStart, setting.preferredWindowEnd)
        val now = LocalDateTime.of(date, target).atZone(zoneId).toInstant()

        given(settingRepository.findAllByEnabledTrue()).willReturn(listOf(setting))
        given(checkInCallRepository.existsByMemberIdAndScheduledDate(2L, date)).willReturn(false)
        given(checkInCallRepository.findTopByMemberIdOrderByScheduledAtDesc(2L)).willReturn(null)
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(2L, listOf(Platform.IOS_VOIP, Platform.ANDROID)),
        ).willReturn(listOf(DeviceToken(memberId = 2L, token = "fcm-2", platform = Platform.ANDROID)))
        given(checkInCallRepository.save(anyCheckInCall())).willReturn(
            CheckInCall(memberId = 2L, scheduledDate = date, scheduledAt = now, id = 77L),
        )
        given(cloneService.list(ListClonesReqDto(2L))).willReturn(emptyList())

        val count = service.dispatchDueCheckInCalls(Clock.fixed(now, zoneId))

        assertEquals(1, count)
        verify(pushSender).sendData(
            "fcm-2",
            Platform.ANDROID,
            mapOf("type" to "CHECK_IN_CALL", "checkInCallId" to "77", "callerName" to "엄마"),
            60L,
        )
    }

    @Test
    fun `안부 전화 푸시 발신자 이름은 수신자의 저장된 언어를 따른다`() {
        val date = LocalDate.of(2026, 12, 21)
        val setting =
            CheckInCallSetting(
                memberId = 3L,
                enabled = true,
                preferredWindowStart = LocalTime.of(10, 0),
                preferredWindowEnd = LocalTime.of(20, 0),
            )
        val target = scheduledTimeFor(3L, date, setting.preferredWindowStart, setting.preferredWindowEnd)
        val now = LocalDateTime.of(date, target).atZone(zoneId).toInstant()

        given(memberService.findLanguage(3L)).willReturn(MemberLanguage.EN)
        given(settingRepository.findAllByEnabledTrue()).willReturn(listOf(setting))
        given(checkInCallRepository.existsByMemberIdAndScheduledDate(3L, date)).willReturn(false)
        given(checkInCallRepository.findTopByMemberIdOrderByScheduledAtDesc(3L)).willReturn(null)
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(3L, listOf(Platform.IOS_VOIP, Platform.ANDROID)),
        ).willReturn(listOf(DeviceToken(memberId = 3L, token = "fcm-3", platform = Platform.ANDROID)))
        given(checkInCallRepository.save(anyCheckInCall())).willReturn(
            CheckInCall(memberId = 3L, scheduledDate = date, scheduledAt = now, id = 88L),
        )
        given(cloneService.list(ListClonesReqDto(3L))).willReturn(emptyList())

        val count = service.dispatchDueCheckInCalls(Clock.fixed(now, zoneId))

        assertEquals(1, count)
        verify(pushSender).sendData(
            "fcm-3",
            Platform.ANDROID,
            mapOf("type" to "CHECK_IN_CALL", "checkInCallId" to "88", "callerName" to "Mom"),
            60L,
        )
    }

    @Test
    fun `오늘 이미 안부 전화를 보낸 회원은 다시 발송하지 않는다`() {
        val date = LocalDate.of(2026, 12, 21)
        val setting = CheckInCallSetting(memberId = 1L, enabled = true)
        val now = LocalDateTime.of(date, LocalTime.of(19, 0)).atZone(zoneId).toInstant()

        given(settingRepository.findAllByEnabledTrue()).willReturn(listOf(setting))
        given(checkInCallRepository.existsByMemberIdAndScheduledDate(1L, date)).willReturn(true)

        val count = service.dispatchDueCheckInCalls(Clock.fixed(now, zoneId))

        assertEquals(0, count)
        verifyNoInteractions(voipPushSender, pushSender)
        verify(checkInCallRepository, never()).save(anyCheckInCall())
    }

    @Test
    fun `응답 대기 시간이 지난 REQUESTED 요청을 MISSED로 전환한다`() {
        val now = Instant.parse("2026-12-21T05:02:00Z")
        val cutoff = now.minusSeconds(60L)
        val pending =
            CheckInCall(
                memberId = 1L,
                scheduledDate = LocalDate.of(2026, 12, 21),
                scheduledAt = cutoff.minusSeconds(5),
                status = CheckInCallStatus.REQUESTED,
                id = 12L,
            )
        given(checkInCallRepository.findLockedAllByStatusAndScheduledAtLessThanEqual(CheckInCallStatus.REQUESTED, cutoff))
            .willReturn(listOf(pending))

        val missed = service.markMissedCheckInCalls(now)

        assertEquals(1, missed)
        assertEquals(CheckInCallStatus.MISSED, pending.status)
        assertEquals(now, pending.respondedAt)
        verify(notificationService).saveNotice(1L, "엄빠", missedCallMessage(MemberLanguage.KO), NotificationKind.AI, null)
    }

    @Test
    fun `알림의 조용한 시간이나 오늘 그만 중이면 걸지 않고, 끝나면 건다`() {
        val now = LocalDateTime.of(2026, 12, 21, 19, 59).atZone(zoneId).toInstant()
        givenDueMembers(1L)
        given(checkInCallRepository.save(anyCheckInCall()))
            .willReturn(CheckInCall(memberId = 1L, scheduledDate = LocalDate.of(2026, 12, 21), scheduledAt = now, id = 5L))
        given(notificationService.isPaused(1L, now)).willReturn(true, false)

        assertEquals(0, service.dispatchDueCheckInCalls(Clock.fixed(now, zoneId)))
        verifyNoInteractions(pushSender, voipPushSender)

        assertEquals(1, service.dispatchDueCheckInCalls(Clock.fixed(now, zoneId)))
    }

    @Test
    fun `본인의 REQUESTED 안부 전화를 거절할 수 있다`() {
        val call =
            CheckInCall(
                memberId = 1L,
                scheduledDate = LocalDate.of(2026, 12, 21),
                scheduledAt = Instant.parse("2026-12-21T05:00:00Z"),
                status = CheckInCallStatus.REQUESTED,
                id = 10L,
            )
        given(checkInCallRepository.findLockedByIdAndMemberId(10L, 1L)).willReturn(call)
        given(checkInCallRepository.save(call)).willReturn(call)

        val res = service.decline(1L, 10L)

        assertEquals(CheckInCallStatus.DECLINED, res.status)
        assertNotNull(res.respondedAt)
    }

    @Test
    fun `다른 회원의 안부 전화를 거절하거나 수락하면 404다`() {
        given(checkInCallRepository.findLockedByIdAndMemberId(10L, 2L)).willReturn(null)

        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.decline(2L, 10L) }.status)
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.accept(2L, 10L, 99L) }.status)
    }

    @Test
    fun `이미 처리된 안부 전화를 다시 거절하거나 수락하면 409다`() {
        listOf(CheckInCallStatus.ACCEPTED, CheckInCallStatus.DECLINED).forEach { status ->
            val answered = todayCall(status, respondedAt = Instant.now())
            given(checkInCallRepository.findLockedByIdAndMemberId(10L, 1L)).willReturn(answered)

            assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.decline(1L, 10L) }.status)
            assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.accept(1L, 10L, 99L) }.status)
            assertEquals(status, answered.status)
        }
    }

    @Test
    fun `MISSED가 된 지 5분 안이면 수락할 수 있지만 거절은 409다`() {
        val missed = todayCall(CheckInCallStatus.MISSED, respondedAt = Instant.now().minusSeconds(240))
        given(checkInCallRepository.findLockedByIdAndMemberId(10L, 1L)).willReturn(missed)
        given(checkInCallRepository.save(missed)).willReturn(missed)

        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.decline(1L, 10L) }.status)
        val res = service.accept(1L, 10L, 300L)

        assertEquals(CheckInCallStatus.ACCEPTED, res.status)
        assertEquals(300L, res.aiCallId)
    }

    @Test
    fun `MISSED가 된 지 5분이 지나면 수락은 409다`() {
        val missed = todayCall(CheckInCallStatus.MISSED, respondedAt = Instant.now().minusSeconds(301))
        given(checkInCallRepository.findLockedByIdAndMemberId(10L, 1L)).willReturn(missed)

        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.accept(1L, 10L, 99L) }.status)
        assertEquals(CheckInCallStatus.MISSED, missed.status)
    }

    @Test
    fun `늦게 받기는 MISSED 시각부터 정확히 5분까지 허용한다`() {
        val missedAt = Instant.parse("2026-12-21T05:01:00Z")
        val missed = todayCall(CheckInCallStatus.MISSED, respondedAt = missedAt)

        assertTrue(missed.canAccept(missedAt.plusSeconds(300), 300L))
        assertFalse(missed.canAccept(missedAt.plusSeconds(300).plusNanos(1), 300L))
    }

    @Test
    fun `허용 목록에 없는 회원의 테스트 발신은 404이고 아무것도 하지 않는다`() {
        val ex = assertFailsWith<ExpectedException> { service.dispatchTestCheckInCall(2L, testClock) }

        assertEquals(HttpStatus.NOT_FOUND, ex.status)
        verifyNoInteractions(checkInCallRepository, deviceTokenRepository, voipPushSender, pushSender)
    }

    @Test
    fun `전화용 토큰이 없으면 테스트 발신은 409이고 오늘 기록을 지우지 않는다`() {
        val ex = assertFailsWith<ExpectedException> { service.dispatchTestCheckInCall(1L, testClock) }

        assertEquals(HttpStatus.CONFLICT, ex.status)
        assertTrue(ex.message.contains("기기"))
        verifyNoInteractions(checkInCallRepository, voipPushSender, pushSender)
    }

    @Test
    fun `테스트 발신은 설정을 보지 않고 새 기록을 커밋한 뒤 트랜잭션 밖에서 푸시를 보낸다`() {
        givenDueMembers(1L)
        clearInvocations(settingRepository)
        val saveStates = mutableListOf<TxState>()
        val pushStates = mutableListOf<TxState>()
        given(checkInCallRepository.save(anyCheckInCall())).willAnswer {
            saveStates += currentTxState()
            it.getArgument<CheckInCall>(0).withId(56L)
        }
        onPush { pushStates += currentTxState() }

        val res = service.dispatchTestCheckInCall(1L, testClock)

        assertEquals(56L, res.id)
        assertEquals(CheckInCallStatus.REQUESTED, res.status)
        assertEquals(testNow, res.scheduledAt)
        assertEquals(listOf(TxState.WRITABLE), saveStates)
        assertEquals(listOf(TxState.NONE), pushStates)
        verifyNoInteractions(settingRepository)
        verify(voipPushSender).sendVoip(
            "voip-1",
            mapOf("type" to "CHECK_IN_CALL", "checkInCallId" to "56", "callerName" to "엄마"),
            testNow.epochSecond + 60L,
        )
    }

    @Test
    fun `오늘 기록이 끝난 상태면 본인의 그 기록만 지우고 새 기록으로 다시 건다`() {
        givenDueMembers(1L)
        given(checkInCallRepository.save(anyCheckInCall())).willAnswer { it.getArgument<CheckInCall>(0).withId(57L) }
        val finished =
            listOf(
                todayCall(CheckInCallStatus.ACCEPTED),
                todayCall(CheckInCallStatus.DECLINED),
                todayCall(CheckInCallStatus.MISSED),
                // 울림 시간이 정확히 끝났지만 아직 MISSED로 바뀌지 않은 기록
                todayCall(CheckInCallStatus.REQUESTED, scheduledAt = testNow.minusSeconds(60)),
            )

        finished.forEach { existing ->
            clearInvocations(checkInCallRepository)
            given(checkInCallRepository.findLockedByMemberIdAndScheduledDate(1L, testDate)).willReturn(existing)

            assertEquals(57L, service.dispatchTestCheckInCall(1L, testClock).id)

            // IDENTITY INSERT가 DELETE보다 먼저 나가면 유일 제약에 걸리므로 flush 순서까지 확인한다.
            inOrder(checkInCallRepository).apply {
                verify(checkInCallRepository).findLockedByMemberIdAndScheduledDate(1L, testDate)
                verify(checkInCallRepository).delete(existing)
                verify(checkInCallRepository).flush()
                verify(checkInCallRepository).save(anyCheckInCall())
            }
            verifyNoMoreInteractions(checkInCallRepository)
        }
    }

    @Test
    fun `울리는 중이면 테스트 발신은 409이고 기록을 지우지 않는다`() {
        givenDueMembers(1L)
        given(checkInCallRepository.findLockedByMemberIdAndScheduledDate(1L, testDate))
            .willReturn(todayCall(CheckInCallStatus.REQUESTED, scheduledAt = testNow.minusSeconds(59)))

        val ex = assertFailsWith<ExpectedException> { service.dispatchTestCheckInCall(1L, testClock) }

        assertEquals(HttpStatus.CONFLICT, ex.status)
        verify(checkInCallRepository, never()).delete(anyCheckInCall())
        verify(checkInCallRepository, never()).save(anyCheckInCall())
        verifyNoInteractions(voipPushSender, pushSender)
    }

    @Test
    fun `동시에 다른 발신이 먼저 저장되면 테스트 발신은 409이고 푸시를 보내지 않는다`() {
        givenDueMembers(1L)
        given(checkInCallRepository.save(anyCheckInCall())).willThrow(DataIntegrityViolationException("uq_check_in_call_member_date"))

        val ex = assertFailsWith<ExpectedException> { service.dispatchTestCheckInCall(1L, testClock) }

        assertEquals(HttpStatus.CONFLICT, ex.status)
        verifyNoInteractions(voipPushSender, pushSender)
    }

    @Test
    fun `본인의 REQUESTED 안부 전화를 수락하면 ACCEPTED로 전환하고 aiCallId를 연결한다`() {
        val call =
            CheckInCall(
                memberId = 1L,
                scheduledDate = LocalDate.of(2026, 12, 21),
                scheduledAt = Instant.parse("2026-12-21T05:00:00Z"),
                status = CheckInCallStatus.REQUESTED,
                id = 10L,
            )
        given(checkInCallRepository.findLockedByIdAndMemberId(10L, 1L)).willReturn(call)
        given(checkInCallRepository.save(call)).willReturn(call)

        val res = service.accept(1L, 10L, 300L)

        assertEquals(CheckInCallStatus.ACCEPTED, res.status)
        assertEquals(300L, res.aiCallId)
        assertNotNull(res.respondedAt)
    }

    @Test
    fun `안부 전화 기록은 읽기 전용이 아닌 트랜잭션에서 저장하고 푸시는 트랜잭션 밖에서 보낸다`() {
        givenDueMembers(1L)
        val saveStates = mutableListOf<TxState>()
        val pushStates = mutableListOf<TxState>()
        given(checkInCallRepository.save(anyCheckInCall())).willAnswer {
            saveStates += currentTxState()
            it.getArgument<CheckInCall>(0).withId(55L)
        }
        onPush { pushStates += currentTxState() }

        val count = service.dispatchDueCheckInCalls(Clock.fixed(dueAt, zoneId))

        assertEquals(1, count)
        assertEquals(listOf(TxState.WRITABLE), saveStates)
        assertEquals(listOf(TxState.NONE), pushStates)
    }

    @Test
    fun `앞 회원의 발송이 오래 걸려도 예정 시각과 만료 시각은 각 발송 시점 기준이다`() {
        givenDueMembers(1L, 2L)
        val clock = MutableClock(dueAt, zoneId)
        val scheduledAts = mutableListOf<Instant>()
        val expirations = mutableListOf<Long>()
        given(checkInCallRepository.save(anyCheckInCall())).willAnswer {
            val call = it.getArgument<CheckInCall>(0)
            scheduledAts += call.scheduledAt
            call.withId(call.memberId)
        }
        onPush { expiration ->
            expirations += expiration
            clock.now = clock.now.plusSeconds(90)
        }

        assertEquals(2, service.dispatchDueCheckInCalls(clock))

        val secondAt = dueAt.plusSeconds(90)
        assertEquals(listOf(dueAt, secondAt), scheduledAts)
        assertEquals(listOf(dueAt.epochSecond + 60L, secondAt.epochSecond + 60L), expirations)
    }

    @Test
    fun `다른 인스턴스가 먼저 저장해 유일 제약에 걸린 회원은 건너뛰고 다음 회원에게는 발송한다`() {
        givenDueMembers(1L, 2L)
        given(checkInCallRepository.save(anyCheckInCall())).willAnswer {
            val call = it.getArgument<CheckInCall>(0)
            if (call.memberId == 1L) throw DataIntegrityViolationException("uq_check_in_call_member_date")
            call.withId(call.memberId)
        }
        var pushCount = 0
        onPush { pushCount++ }

        assertEquals(1, service.dispatchDueCheckInCalls(Clock.fixed(dueAt, zoneId)))
        assertEquals(1, pushCount)
    }

    // 두 회원의 무작위 예정 시각이 모두 지난 때
    private val dueAt =
        LocalDate.of(2026, 12, 21).let { date ->
            val target = listOf(1L, 2L).maxOf { scheduledTimeFor(it, date, LocalTime.of(10, 0), LocalTime.of(20, 0)) }
            LocalDateTime.of(date, target).atZone(zoneId).toInstant()
        }

    // 기본 선호 시간대(10~20시) 밖의 시각
    private val testDate = LocalDate.of(2026, 12, 21)
    private val testNow = LocalDateTime.of(testDate, LocalTime.of(23, 0)).atZone(zoneId).toInstant()
    private val testClock = Clock.fixed(testNow, zoneId)

    private fun todayCall(
        status: CheckInCallStatus,
        scheduledAt: Instant = testNow.minusSeconds(3600),
        respondedAt: Instant? = null,
    ) = CheckInCall(
        memberId = 1L,
        scheduledDate = testDate,
        scheduledAt = scheduledAt,
        status = status,
        respondedAt = respondedAt,
        id = 10L,
    )

    private fun givenDueMembers(vararg memberIds: Long) {
        given(settingRepository.findAllByEnabledTrue()).willReturn(
            memberIds.map {
                CheckInCallSetting(
                    memberId = it,
                    enabled = true,
                    preferredWindowStart = LocalTime.of(10, 0),
                    preferredWindowEnd = LocalTime.of(20, 0),
                )
            },
        )
        memberIds.forEach {
            given(deviceTokenRepository.findAllByMemberIdAndPlatformIn(it, listOf(Platform.IOS_VOIP, Platform.ANDROID)))
                .willReturn(listOf(DeviceToken(memberId = it, token = "voip-$it", platform = Platform.IOS_VOIP)))
        }
    }

    private fun onPush(block: (Long) -> Unit) {
        willAnswer { block(it.getArgument(2)) }.given(voipPushSender).sendVoip(anyString(), anyMap(), anyLong())
    }

    private fun CheckInCall.withId(id: Long) =
        CheckInCall(memberId = memberId, scheduledDate = scheduledDate, scheduledAt = scheduledAt, status = status, id = id)

    private class MutableClock(
        var now: Instant,
        private val zone: ZoneId,
    ) : Clock() {
        override fun getZone(): ZoneId = zone

        override fun withZone(zone: ZoneId): Clock = MutableClock(now, zone)

        override fun instant(): Instant = now
    }

    private fun anyCheckInCall(): CheckInCall {
        any(CheckInCall::class.java)
        return CheckInCall(memberId = 0L, scheduledDate = LocalDate.EPOCH, scheduledAt = Instant.EPOCH)
    }

    @Test
    fun `부모가 꺼 둔 클론은 안부 전화를 걸지 않고 켜진 다른 클론이 건다`() {
        fun clone(
            id: Long,
            label: ParentLabel,
            enabled: Boolean,
        ) = CloneResDto(id, 1L, id * 10, label, CloneStatus.ACTIVE, Instant.EPOCH, Instant.EPOCH, enabled)
        val mom = clone(1L, ParentLabel.MOM, enabled = true)
        given(cloneService.list(ListClonesReqDto(1L))).willReturn(listOf(clone(2L, ParentLabel.DAD, enabled = false), mom))
        assertEquals(CheckInCaller(ParentLabel.MOM, mom), service.findCaller(1L))

        given(cloneService.list(ListClonesReqDto(1L))).willReturn(listOf(clone(2L, ParentLabel.DAD, enabled = false)))
        assertEquals(CheckInCaller(ParentLabel.DAD, null), service.findCaller(1L))
    }
}
