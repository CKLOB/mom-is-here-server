package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleResDto
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.routine.RoutineCategory
import com.cklob.momishere.domain.routine.RoutineTask
import com.cklob.momishere.domain.routine.RoutineTaskRepository
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationServiceImplTest {
    private val settingRepository =
        mock(NotificationSettingRepository::class.java).apply { given(findByMemberId(anyLong())).willReturn(awakeSetting(1L)) }
    private val deviceTokenRepository = mock(DeviceTokenRepository::class.java)
    private val sentRepository = mock(SentNotificationRepository::class.java)

    // DB처럼 저장할 때 id를 붙여 돌려준다.
    private val historyRepository =
        mock(NotificationHistoryRepository::class.java).apply {
            given(save(anyHistory())).willAnswer {
                val saved = it.getArgument<NotificationHistory>(0)
                NotificationHistory(
                    memberId = saved.memberId,
                    kind = saved.kind,
                    title = saved.title,
                    body = saved.body,
                    deepLink = saved.deepLink,
                    createdAt = saved.createdAt,
                    id = 77L,
                )
            }
        }
    private val pushSender = mock(PushSender::class.java)
    private val routineTaskRepository = mock(RoutineTaskRepository::class.java)
    private val styleService = mock(AiStyleService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }
    private val properties = NotificationProperties(historyRetentionDays = 30)

    // AI_BASE_URL이 비어 있어 모든 호출이 503으로 실패한다.
    private val service =
        NotificationServiceImpl(
            settingRepository,
            deviceTokenRepository,
            sentRepository,
            historyRepository,
            pushSender,
            styleService,
            memberService,
            AiServiceClient(RestClient.builder(), AiServiceProperties()),
            properties,
            TransactionTemplate(InMemoryTransactionManager()),
            routineTaskRepository,
        )

    @Test
    fun `AI 서비스가 실패해도 템플릿 문구로 잔소리를 보내고 이력을 저장한다`() {
        given(settingRepository.findByMemberId(1L)).willReturn(awakeSetting(memberId = 1L))
        given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(1L, listOf(Platform.ANDROID, Platform.IOS)),
        ).willReturn(listOf(DeviceToken(memberId = 1L, token = "t", platform = Platform.IOS)))

        service.sendNagging(1L, "빨래", 2)

        val expectedBody = buildNaggingMessage("빨래", NotificationIntensity.MEDIUM)
        verify(pushSender).send("t", Platform.IOS, "엄빠", expectedBody, pushData("/routines"))

        val captor = ArgumentCaptor.forClass(NotificationHistory::class.java)
        verify(historyRepository).save(captureHistory(captor))
        assertEquals(1L, captor.value.memberId)
        assertEquals(NotificationKind.CARE, captor.value.kind)
        assertEquals("엄빠", captor.value.title)
        assertEquals(expectedBody, captor.value.body)
        assertEquals("/routines", captor.value.deepLink)
        assertNull(captor.value.readAt)
    }

    @Test
    fun `스누즈로 건너뛴 잔소리는 AI 호출과 기록 없이 넘어가고 다음 실행에서 발송한다`() {
        val setting = awakeSetting(memberId = 1L, snoozeUntil = Instant.now().plusSeconds(3600))
        givenNaggingTarget(setting)

        service.sendNagging(1L, "빨래", 1)

        verifyNaggingSkipped()

        setting.snoozeUntil = Instant.now().minusSeconds(1)
        service.sendNagging(1L, "빨래", 1)

        verifyNaggingPushed("빨래")
    }

    @Test
    fun `방해 금지 시간에 건너뛴 잔소리는 AI 호출과 기록 없이 넘어가고 다음 실행에서 발송한다`() {
        val setting = NotificationSetting(memberId = 1L, quietHoursStart = LocalTime.MIN, quietHoursEnd = LocalTime.MAX)
        givenNaggingTarget(setting)

        service.sendNagging(1L, "설거지", 0)

        verifyNaggingSkipped()

        setting.quietHoursEnd = LocalTime.MIN
        service.sendNagging(1L, "설거지", 0)

        verifyNaggingPushed("설거지")
    }

    @Test
    fun `잔소리 종류를 끈 회원은 스누즈 중에도 푸시 없이 이력을 저장한다`() {
        givenNaggingTarget(
            awakeSetting(memberId = 1L, careEnabled = false, snoozeUntil = Instant.now().plusSeconds(3600)),
        )

        service.sendNagging(1L, "빨래", 1)

        verify(historyRepository).save(anyHistory())
        verify(sentRepository).save(anySent())
        verifyNoInteractions(pushSender)
    }

    @Test
    fun `같은 할 일은 하루 한 번만 보낸다`() {
        givenNaggingTarget(awakeSetting(memberId = 1L))
        given(sentRepository.existsByMemberIdAndDedupKey(anyLong(), anyString())).willReturn(true)

        service.sendNagging(1L, "빨래", 1)

        verifyNaggingSkipped()
    }

    @Test
    fun `하루 한도에 닿으면 잔소리를 보내지 않는다`() {
        givenNaggingTarget(awakeSetting(memberId = 1L))
        given(sentRepository.countByMemberIdAndSentAtAfter(anyLong(), anyInstant())).willReturn(2L)

        service.sendNagging(1L, "빨래", 1)

        verifyNaggingSkipped()
    }

    @Test
    fun `알림을 끈 회원에게는 잔소리 이력도 저장하지 않는다`() {
        given(settingRepository.findByMemberId(1L)).willReturn(awakeSetting(memberId = 1L, enabled = false))

        service.sendNagging(1L, "빨래", 1)

        verify(historyRepository, never()).save(anyHistory())
        verifyNoInteractions(pushSender)
    }

    @Test
    fun `본인 소유 디바이스 토큰이면 삭제한다`() {
        val token = DeviceToken(memberId = 1L, token = "tok", platform = Platform.ANDROID)
        given(deviceTokenRepository.findByToken("tok")).willReturn(token)

        service.deleteDeviceToken(1L, "tok")

        verify(deviceTokenRepository).delete(token)
    }

    @Test
    fun `다른 회원 소유 토큰이면 삭제하지 않는다`() {
        val token = DeviceToken(memberId = 2L, token = "tok", platform = Platform.ANDROID)
        given(deviceTokenRepository.findByToken("tok")).willReturn(token)

        service.deleteDeviceToken(1L, "tok")

        verify(deviceTokenRepository, never()).delete(token)
    }

    @Test
    fun `토큰이 이미 없으면 그대로 멱등하게 끝난다`() {
        given(deviceTokenRepository.findByToken("tok")).willReturn(null)

        service.deleteDeviceToken(1L, "tok")

        verify(deviceTokenRepository, never()).delete(any(DeviceToken::class.java))
    }

    @Test
    fun `일반 알림 발송 시 종류와 딥링크를 포함해 이력을 저장하고 푸시를 보낸다`() {
        given(settingRepository.findByMemberId(2L)).willReturn(awakeSetting(memberId = 2L))
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(2L, listOf(Platform.ANDROID, Platform.IOS)),
        ).willReturn(listOf(DeviceToken(memberId = 2L, token = "tok", platform = Platform.ANDROID)))

        sendNotice(
            memberId = 2L,
            title = "엄빠",
            body = "부모님이 질문에 답했어요.",
            kind = NotificationKind.FAMILY,
            deepLink = "/family/questions/9",
        )

        val captor = ArgumentCaptor.forClass(NotificationHistory::class.java)
        verify(historyRepository).save(captureHistory(captor))
        assertEquals(2L, captor.value.memberId)
        assertEquals(NotificationKind.FAMILY, captor.value.kind)
        assertEquals("/family/questions/9", captor.value.deepLink)
        verify(pushSender).send(
            "tok",
            Platform.ANDROID,
            "엄빠",
            "부모님이 질문에 답했어요.",
            pushData("/family/questions/9"),
        )
    }

    @Test
    fun `딥링크가 없는 알림은 푸시 data에 notificationId만 넣는다`() {
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(2L, listOf(Platform.ANDROID, Platform.IOS)),
        ).willReturn(listOf(DeviceToken(memberId = 2L, token = "tok", platform = Platform.IOS)))

        sendNotice(2L, "엄빠", "안녕", NotificationKind.FAMILY, null)

        verify(pushSender).send("tok", Platform.IOS, "엄빠", "안녕", mapOf("notificationId" to "77"))
    }

    @Test
    fun `일반 알림도 스누즈 중에는 푸시를 생략하고 이력은 남긴다`() {
        given(settingRepository.findByMemberId(2L)).willReturn(
            awakeSetting(memberId = 2L, snoozeUntil = Instant.now().plusSeconds(600)),
        )

        sendNotice(2L, "엄빠", "질문이 도착했어요.", NotificationKind.FAMILY, "/family/questions/1")

        verify(historyRepository).save(anyHistory())
        verifyNoInteractions(pushSender)
    }

    @Test
    fun `알림 목록을 커서 없이 최신순으로 조회하고 다음 커서를 계산한다`() {
        val now = Instant.now()
        val rows =
            listOf(
                NotificationHistory(memberId = 1L, kind = NotificationKind.CARE, title = "엄빠", body = "3", createdAt = now, id = 30L),
                NotificationHistory(memberId = 1L, kind = NotificationKind.FAMILY, title = "엄빠", body = "2", createdAt = now, id = 20L),
                NotificationHistory(memberId = 1L, kind = NotificationKind.AI, title = "엄빠", body = "1", createdAt = now, id = 10L),
            )
        given(historyRepository.findAllByMemberIdOrderByIdDesc(1L, PageRequest.of(0, 3))).willReturn(rows)

        val res = service.listNotifications(1L, QueryNotificationHistoryReqDto(cursor = null, size = 2))

        assertEquals(listOf(30L, 20L), res.items.map { it.id })
        assertTrue(res.hasNext)
        assertEquals(20L, res.nextCursor)
    }

    @Test
    fun `커서 이후 마지막 페이지면 hasNext가 false이고 nextCursor가 null이다`() {
        val rows =
            listOf(
                NotificationHistory(memberId = 1L, kind = NotificationKind.ROUTINE, title = "엄빠", body = "1", id = 10L),
            )
        given(historyRepository.findAllByMemberIdAndIdLessThanOrderByIdDesc(1L, 20L, PageRequest.of(0, 3))).willReturn(rows)

        val res = service.listNotifications(1L, QueryNotificationHistoryReqDto(cursor = 20L, size = 2))

        assertEquals(listOf(10L), res.items.map { it.id })
        assertFalse(res.hasNext)
        assertNull(res.nextCursor)
    }

    @Test
    fun `안 읽은 알림 수를 조회한다`() {
        given(historyRepository.countByMemberIdAndReadAtIsNull(1L)).willReturn(5L)

        val res = service.getUnreadCount(1L)

        assertEquals(5L, res.unreadCount)
    }

    @Test
    fun `알림 한 건을 읽음 처리하면 readAt이 채워진다`() {
        val history = NotificationHistory(memberId = 1L, kind = NotificationKind.CARE, title = "엄빠", body = "빨래", id = 15L)
        given(historyRepository.findByIdAndMemberId(15L, 1L)).willReturn(history)

        val res = service.markAsRead(1L, 15L)

        assertNotNull(res.readAt)
        verify(historyRepository).save(history)
    }

    @Test
    fun `이미 읽은 알림을 다시 읽음 처리해도 기존 readAt을 유지한다`() {
        val alreadyReadAt = Instant.parse("2026-12-17T00:00:00Z")
        val history =
            NotificationHistory(
                memberId = 1L,
                kind = NotificationKind.CARE,
                title = "엄빠",
                body = "빨래",
                readAt = alreadyReadAt,
                id = 15L,
            )
        given(historyRepository.findByIdAndMemberId(15L, 1L)).willReturn(history)

        val res = service.markAsRead(1L, 15L)

        assertEquals(alreadyReadAt, res.readAt)
        verify(historyRepository, never()).save(anyHistory())
    }

    @Test
    fun `본인 소유가 아니거나 없는 알림을 읽음 처리하면 404다`() {
        given(historyRepository.findByIdAndMemberId(99L, 1L)).willReturn(null)

        val ex = assertFailsWith<ExpectedException> { service.markAsRead(1L, 99L) }

        assertEquals(HttpStatus.NOT_FOUND, ex.status)
    }

    @Test
    fun `전체 읽음 처리는 갱신된 건수를 돌려준다`() {
        given(historyRepository.markAllAsRead(anyLong(), anyInstant())).willReturn(4)

        val res = service.markAllAsRead(1L)

        assertEquals(4, res.updatedCount)
    }

    @Test
    fun `보관 기간이 지난 알림 이력을 삭제한다`() {
        val beforeCall = Instant.now().minus(30, ChronoUnit.DAYS)
        given(historyRepository.deleteAllByCreatedAtBefore(anyInstant())).willReturn(7)

        val deleted = service.deleteExpiredHistories()

        val afterCall = Instant.now().minus(30, ChronoUnit.DAYS)
        assertEquals(7, deleted)
        val captor = ArgumentCaptor.forClass(Instant::class.java)
        verify(historyRepository).deleteAllByCreatedAtBefore(captureInstant(captor))
        assertTrue(!captor.value.isBefore(beforeCall) && !captor.value.isAfter(afterCall))
    }

    @Test
    fun `강도를 AI 서비스 숫자로 바꾼다`() {
        assertEquals(
            listOf(1, 2, 3),
            NotificationIntensity.entries.map { it.toNagIntensity().value },
        )
    }

    @Test
    fun `같은 토큰을 연속 두 번 등록하면 삭제 없이 기존 행을 갱신해 1건만 유지한다`() {
        val store = linkedMapOf<Long, DeviceToken>()
        var nextId = 1L
        given(deviceTokenRepository.findByToken(anyString())).willAnswer { invocation ->
            val token = invocation.getArgument<String>(0)
            store.values.find { it.token == token }
        }
        given(deviceTokenRepository.save(anyDeviceToken())).willAnswer { invocation ->
            val entity = invocation.getArgument<DeviceToken>(0)
            val id = entity.id
            if (id == null) {
                require(store.values.none { it.token == entity.token }) { "duplicate token: ${entity.token}" }
                val assignedId = nextId++
                val persisted =
                    DeviceToken(
                        memberId = entity.memberId,
                        token = entity.token,
                        platform = entity.platform,
                        registeredAt = entity.registeredAt,
                        id = assignedId,
                    )
                store[assignedId] = persisted
                persisted
            } else {
                store[id] = entity
                entity
            }
        }

        val reqDto = RegisterDeviceTokenReqDto(token = "fcm-token-1", platform = Platform.IOS)
        service.registerDeviceToken(1L, reqDto)
        val firstRow = store.values.single()
        val firstRegisteredAt = Instant.parse("2026-01-01T00:00:00Z")
        firstRow.registeredAt = firstRegisteredAt

        service.registerDeviceToken(1L, reqDto)

        assertEquals(1, store.size)
        val updatedRow = store.values.single()
        assertEquals(firstRow.id, updatedRow.id)
        assertEquals(1L, updatedRow.memberId)
        assertEquals("fcm-token-1", updatedRow.token)
        assertEquals(Platform.IOS, updatedRow.platform)
        assertTrue(updatedRow.registeredAt.isAfter(firstRegisteredAt))
        verify(deviceTokenRepository, never()).delete(anyDeviceToken())
        verify(deviceTokenRepository, never()).deleteByToken(anyString())
    }

    @Test
    fun `다른 회원이 같은 토큰을 등록하면 삭제 없이 소유자와 플랫폼과 등록 시각을 갱신한다`() {
        val oldRegisteredAt = Instant.parse("2026-01-01T00:00:00Z")
        val existing =
            DeviceToken(
                memberId = 1L,
                token = "fcm-token-shared",
                platform = Platform.IOS,
                registeredAt = oldRegisteredAt,
                id = 10L,
            )
        given(deviceTokenRepository.findByToken("fcm-token-shared")).willReturn(existing)
        given(deviceTokenRepository.save(existing)).willReturn(existing)

        service.registerDeviceToken(2L, RegisterDeviceTokenReqDto(token = "fcm-token-shared", platform = Platform.ANDROID))

        assertEquals(10L, existing.id)
        assertEquals(2L, existing.memberId)
        assertEquals(Platform.ANDROID, existing.platform)
        assertTrue(existing.registeredAt.isAfter(oldRegisteredAt))
        verify(deviceTokenRepository).save(existing)
        verify(deviceTokenRepository, never()).delete(anyDeviceToken())
        verify(deviceTokenRepository, never()).deleteByToken(anyString())
    }

    @Test
    fun `일반 알림 발송 대상 조회에서 IOS_VOIP 플랫폼 토큰은 제외된다`() {
        given(settingRepository.findByMemberId(3L)).willReturn(awakeSetting(memberId = 3L))
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(3L, listOf(Platform.ANDROID, Platform.IOS)),
        ).willReturn(emptyList())

        sendNotice(3L, "엄빠", "새 소식이 있어요.", NotificationKind.FAMILY, null)

        verify(deviceTokenRepository).findAllByMemberIdAndPlatformIn(3L, listOf(Platform.ANDROID, Platform.IOS))
        verify(deviceTokenRepository, never()).findAllByMemberId(3L)
        verifyNoInteractions(pushSender)
    }

    @Test
    fun `잔소리 알림을 끄면 푸시는 보내지 않지만 이력은 저장한다`() {
        given(settingRepository.findByMemberId(1L)).willReturn(
            awakeSetting(memberId = 1L, careEnabled = false, familyEnabled = true),
        )
        given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))

        service.sendNagging(1L, "빨래", 1)

        val captor = ArgumentCaptor.forClass(NotificationHistory::class.java)
        verify(historyRepository).save(captureHistory(captor))
        assertEquals(NotificationKind.CARE, captor.value.kind)
        verify(sentRepository).save(anySent())
        verifyNoInteractions(pushSender)
    }

    @Test
    fun `가족 알림을 끄면 푸시는 보내지 않지만 이력은 저장한다`() {
        given(settingRepository.findByMemberId(2L)).willReturn(
            awakeSetting(memberId = 2L, careEnabled = true, familyEnabled = false),
        )

        sendNotice(2L, "엄빠", "부모님이 질문에 답했어요.", NotificationKind.FAMILY, "/family/questions/3")

        val captor = ArgumentCaptor.forClass(NotificationHistory::class.java)
        verify(historyRepository).save(captureHistory(captor))
        assertEquals(NotificationKind.FAMILY, captor.value.kind)
        verifyNoInteractions(pushSender)
    }

    @Test
    fun `가족 알림이 꺼져 있어도 잔소리 알림이 켜져 있으면 잔소리 푸시를 보낸다`() {
        given(settingRepository.findByMemberId(1L)).willReturn(
            awakeSetting(memberId = 1L, careEnabled = true, familyEnabled = false),
        )
        given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(1L, listOf(Platform.ANDROID, Platform.IOS)),
        ).willReturn(listOf(DeviceToken(memberId = 1L, token = "tok", platform = Platform.IOS)))

        service.sendNagging(1L, "설거지", 0)

        verify(historyRepository).save(anyHistory())
        verify(pushSender).send("tok", Platform.IOS, "엄빠", buildNaggingMessage("설거지", NotificationIntensity.MEDIUM), pushData("/routines"))
    }

    @Test
    fun `잔소리 알림이 꺼져 있어도 가족 알림이 켜져 있으면 가족 푸시를 보낸다`() {
        given(settingRepository.findByMemberId(2L)).willReturn(
            awakeSetting(memberId = 2L, careEnabled = false, familyEnabled = true),
        )
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(2L, listOf(Platform.ANDROID, Platform.IOS)),
        ).willReturn(listOf(DeviceToken(memberId = 2L, token = "tok", platform = Platform.ANDROID)))

        sendNotice(2L, "엄빠", "자녀가 질문을 보냈어요.", NotificationKind.FAMILY, "/family/questions/5")

        verify(historyRepository).save(anyHistory())
        verify(pushSender).send(
            "tok",
            Platform.ANDROID,
            "엄빠",
            "자녀가 질문을 보냈어요.",
            pushData("/family/questions/5"),
        )
    }

    @Test
    fun `설정 행이 없는 회원이 처음 저장하면 upsert로 행을 만든 뒤 값을 채운다`() {
        val createdRow = NotificationSetting(memberId = 5L, id = 20L)
        given(settingRepository.findByMemberId(5L)).willReturn(null, createdRow)
        given(settingRepository.save(createdRow)).willReturn(createdRow)

        val res =
            service.updateSetting(
                5L,
                UpdateNotificationSettingReqDto(enabled = true, intensity = NotificationIntensity.LOW),
            )

        verify(settingRepository).insertDefaultIfAbsent(5L)
        assertEquals(NotificationIntensity.LOW, res.intensity)
    }

    @Test
    fun `설정 행이 이미 있으면 upsert 없이 그대로 갱신한다`() {
        val existing = NotificationSetting(memberId = 1L, id = 10L)
        given(settingRepository.findByMemberId(1L)).willReturn(existing)
        given(settingRepository.save(existing)).willReturn(existing)

        service.updateSetting(1L, UpdateNotificationSettingReqDto(enabled = true, intensity = NotificationIntensity.LOW))

        verify(settingRepository, never()).insertDefaultIfAbsent(anyLong())
    }

    @Test
    fun `설정 변경 시 careEnabled와 familyEnabled를 생략하면 기존 값을 유지한다`() {
        val existing =
            NotificationSetting(
                memberId = 1L,
                enabled = true,
                careEnabled = false,
                familyEnabled = false,
                intensity = NotificationIntensity.MEDIUM,
                id = 10L,
            )
        given(settingRepository.findByMemberId(1L)).willReturn(existing)
        given(settingRepository.save(existing)).willReturn(existing)

        val res =
            service.updateSetting(
                1L,
                UpdateNotificationSettingReqDto(
                    enabled = true,
                    intensity = NotificationIntensity.HIGH,
                    quietHoursStart = LocalTime.of(22, 0),
                    quietHoursEnd = LocalTime.of(7, 0),
                ),
            )

        assertFalse(res.careEnabled)
        assertFalse(res.familyEnabled)
        assertEquals(NotificationIntensity.HIGH, res.intensity)
    }

    @Test
    fun `설정 변경 시 전달한 종류별 값만 갱신하고 생략한 필드는 유지한다`() {
        val existing =
            NotificationSetting(
                memberId = 1L,
                enabled = true,
                careEnabled = true,
                familyEnabled = true,
                id = 10L,
            )
        given(settingRepository.findByMemberId(1L)).willReturn(existing)
        given(settingRepository.save(existing)).willReturn(existing)

        val res =
            service.updateSetting(
                1L,
                UpdateNotificationSettingReqDto(
                    enabled = true,
                    intensity = NotificationIntensity.LOW,
                    careEnabled = false,
                    familyEnabled = null,
                ),
            )

        assertFalse(res.careEnabled)
        assertTrue(res.familyEnabled)
    }

    @Test
    fun `일정 알림은 기본으로 켜져 있고 보낸 값으로만 바꾼다`() {
        val existing = NotificationSetting(memberId = 1L, id = 10L)
        given(settingRepository.findByMemberId(1L)).willReturn(existing)
        given(settingRepository.save(existing)).willReturn(existing)
        val req = UpdateNotificationSettingReqDto(enabled = true, intensity = NotificationIntensity.MEDIUM)

        assertTrue(service.updateSetting(1L, req).eventReminderEnabled)
        assertFalse(service.updateSetting(1L, req.copy(eventReminderEnabled = false)).eventReminderEnabled)
        assertFalse(service.updateSetting(1L, req).eventReminderEnabled)
    }

    @Test
    fun `깨워주기 제안은 기본으로 꺼져 있고 보낸 값으로만 바꾼다`() {
        val existing = NotificationSetting(memberId = 1L, id = 10L)
        given(settingRepository.findByMemberId(1L)).willReturn(existing)
        given(settingRepository.save(existing)).willReturn(existing)
        val req = UpdateNotificationSettingReqDto(enabled = true, intensity = NotificationIntensity.MEDIUM)

        assertFalse(service.updateSetting(1L, req).wakeUpProposalEnabled)
        assertTrue(service.updateSetting(1L, req.copy(wakeUpProposalEnabled = true)).wakeUpProposalEnabled)
        assertTrue(service.updateSetting(1L, req).wakeUpProposalEnabled)
    }

    @Test
    fun `깨워주기 제안은 켠 회원에게만 보내고 하루 한도에 세며 링크를 넣는다`() {
        val now = Instant.now()

        fun save() = service.saveWakeUpProposal(1L, "WAKE_UP:2026-12-25", "엄빠", "깨워 줄까요?", "/wake-up-proposals/3", now)
        givenNaggingTarget(awakeSetting(memberId = 1L))
        assertNull(save())
        verify(sentRepository, never()).save(anySent())

        givenNaggingTarget(awakeSetting(memberId = 1L).apply { wakeUpProposalEnabled = true })
        assertEquals("/wake-up-proposals/3", save()?.data?.get("deepLink"))
        verify(sentRepository).save(anySent())

        given(sentRepository.countByMemberIdAndSentAtAfter(anyLong(), anyInstant())).willReturn(2L)
        assertNull(save())
    }

    @Test
    fun `일정 알림은 하루 한도에 세도록 기록하고 이력과 푸시를 만든다`() {
        givenNaggingTarget(awakeSetting(memberId = 1L))
        val now = Instant.now()

        val push = service.saveEventReminder(1L, "EVENT:5:1", "엄빠", "14:00에 '치과' 일정이 있어요.", now)

        assertEquals(PushMessage(mapOf("t" to Platform.IOS), "엄빠", "14:00에 '치과' 일정이 있어요.", mapOf("notificationId" to "77")), push)
        val sent = ArgumentCaptor.forClass(SentNotification::class.java)
        verify(sentRepository).save(captureSent(sent))
        assertEquals(listOf(1L, "EVENT:5:1", now), listOf(sent.value.memberId, sent.value.dedupKey, sent.value.sentAt))
        verify(historyRepository).save(anyHistory())
    }

    @Test
    fun `끄거나 쉬는 중이거나 이미 보냈거나 하루 한도에 닿으면 일정 알림을 기록도 하지 않는다`() {
        val now = Instant.now()
        val blocks =
            listOf<(NotificationSetting) -> Unit>(
                { it.enabled = false },
                { it.careEnabled = false },
                { it.eventReminderEnabled = false },
                { it.snoozeUntil = now.plusSeconds(60) },
                {
                    it.quietHoursStart = LocalTime.MIN
                    it.quietHoursEnd = LocalTime.MAX
                },
                { given(sentRepository.countByMemberIdAndSentAtAfter(anyLong(), anyInstant())).willReturn(2L) },
                { given(sentRepository.existsByMemberIdAndDedupKey(1L, "EVENT:5:1")).willReturn(true) },
            )

        blocks.forEach { block ->
            givenNaggingTarget(awakeSetting(memberId = 1L).also(block))
            assertNull(service.saveEventReminder(1L, "EVENT:5:1", "엄빠", "일정", now))
        }

        verify(sentRepository, never()).save(anySent())
        verify(historyRepository, never()).save(anyHistory())
    }

    @Test
    fun `조용한 시간을 정한 적이 없으면 밤 11시부터 아침 8시까지 쉰다`() {
        fun at(time: String) = LocalDateTime.parse("2026-12-23T$time").atZone(ZoneId.systemDefault()).toInstant()

        given(settingRepository.findByMemberId(8L)).willReturn(NotificationSetting(memberId = 8L))
        given(settingRepository.findByMemberId(9L)).willReturn(null)

        listOf(8L, 9L).forEach { memberId ->
            assertEquals(
                listOf(false, true, true, false),
                listOf("22:59", "23:00", "07:59", "08:00").map { service.isPaused(memberId, at(it)) },
            )
            assertEquals(LocalTime.of(23, 0), service.getSetting(memberId).quietHoursStart)
            assertEquals(LocalTime.of(8, 0), service.getSetting(memberId).quietHoursEnd)
        }
    }

    @Test
    fun `설정이 없는 회원의 조회 응답은 종류별 받기가 모두 true다`() {
        given(settingRepository.findByMemberId(9L)).willReturn(null)

        val res = service.getSetting(9L)

        assertTrue(res.enabled)
        assertTrue(res.careEnabled)
        assertTrue(res.familyEnabled)
    }

    @Test
    fun `스케줄 잔소리 푸시는 수신자의 저장된 언어로 제목과 대체 문구를 보낸다`() {
        given(memberService.findLanguage(1L)).willReturn(MemberLanguage.JA)
        given(settingRepository.findByMemberId(1L)).willReturn(awakeSetting(memberId = 1L))
        given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(1L, listOf(Platform.ANDROID, Platform.IOS)),
        ).willReturn(listOf(DeviceToken(memberId = 1L, token = "tok-ja", platform = Platform.IOS)))

        service.sendNagging(1L, "洗濯", 2)

        val expectedBody = buildNaggingMessage("洗濯", NotificationIntensity.MEDIUM, MemberLanguage.JA)
        verify(pushSender).send("tok-ja", Platform.IOS, "ママ来た", expectedBody, pushData("/routines"))
        val captor = ArgumentCaptor.forClass(NotificationHistory::class.java)
        verify(historyRepository).save(captureHistory(captor))
        assertEquals("ママ来た", captor.value.title)
        assertEquals(expectedBody, captor.value.body)
    }

    @Test
    fun `루틴 잔소리는 ROUTINE 키를 루틴 이름으로 바꿔 기본 문구와 푸시에 쓴다`() {
        givenNaggingTarget(awakeSetting(memberId = 1L))
        given(routineTaskRepository.findByIdAndMemberId(12L, 1L)).willReturn(
            RoutineTask(memberId = 1L, name = "빨래", category = RoutineCategory.LAUNDRY, id = 12L),
        )

        service.sendNagging(1L, "ROUTINE:12", 2)

        val expectedBody = buildNaggingMessage("빨래", NotificationIntensity.MEDIUM)
        verify(pushSender).send("t", Platform.IOS, "엄빠", expectedBody, pushData("/routines"))
        val captor = ArgumentCaptor.forClass(NotificationHistory::class.java)
        verify(historyRepository).save(captureHistory(captor))
        assertEquals(expectedBody, captor.value.body)
    }

    @Test
    fun `루틴 잔소리는 AI 요청의 task에도 루틴 이름을 넣고 내부 키는 넣지 않는다`() {
        var capturedBody: String? = null
        val server =
            com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
                createContext("/v1/nags") { exchange ->
                    capturedBody = exchange.requestBody.readAllBytes().decodeToString()
                    val body = """{"text":"빨래 할 때가 됐어요."}""".toByteArray()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
                start()
            }
        try {
            val aiClient =
                AiServiceClient(
                    RestClient.builder(),
                    AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "svc-token"),
                )
            val svc =
                NotificationServiceImpl(
                    settingRepository,
                    deviceTokenRepository,
                    sentRepository,
                    historyRepository,
                    pushSender,
                    styleService,
                    memberService,
                    aiClient,
                    properties,
                    TransactionTemplate(InMemoryTransactionManager()),
                    routineTaskRepository,
                )
            givenNaggingTarget(awakeSetting(memberId = 1L))
            given(routineTaskRepository.findByIdAndMemberId(12L, 1L)).willReturn(
                RoutineTask(memberId = 1L, name = "빨래", category = RoutineCategory.LAUNDRY, id = 12L),
            )

            svc.sendNagging(1L, "ROUTINE:12", 2)

            assertTrue(capturedBody!!.contains("\"task\":\"빨래\""))
            assertFalse(capturedBody!!.contains("ROUTINE"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `루틴을 찾지 못하거나 id를 읽을 수 없으면 잔소리를 보내지 않고 기록도 남기지 않는다`() {
        val activityKeys =
            listOf(
                "ROUTINE:12", // 삭제됐거나 존재하지 않는 루틴
                "ROUTINE:notanumber", // id를 숫자로 읽을 수 없는 키
            )

        activityKeys.forEach { activityKey ->
            givenNaggingTarget(awakeSetting(memberId = 1L))

            service.sendNagging(1L, activityKey, 2)

            verifyNoInteractions(styleService)
            verify(historyRepository, never()).save(anyHistory())
            verify(sentRepository, never()).save(anySent())
            verifyNoInteractions(pushSender)
        }
    }

    @Test
    fun `다른 회원 소유 루틴이면 잔소리를 보내지 않는다`() {
        givenNaggingTarget(awakeSetting(memberId = 1L))
        given(routineTaskRepository.findByIdAndMemberId(12L, 2L)).willReturn(
            RoutineTask(memberId = 2L, name = "다른 사람 루틴", category = RoutineCategory.LAUNDRY, id = 12L),
        )

        service.sendNagging(1L, "ROUTINE:12", 2)

        verifyNoInteractions(styleService)
        verify(historyRepository, never()).save(anyHistory())
        verify(sentRepository, never()).save(anySent())
        verifyNoInteractions(pushSender)
    }

    @Test
    fun `AI 잔소리 요청 본문에 회원 language를 소문자로 포함한다`() {
        var capturedBody: String? = null
        val server =
            com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
                createContext("/v1/nags") { exchange ->
                    capturedBody = exchange.requestBody.readAllBytes().decodeToString()
                    val body = """{"text":"Time to do laundry!"}""".toByteArray()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
                start()
            }
        try {
            val aiClient =
                AiServiceClient(
                    RestClient.builder(),
                    AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "svc-token"),
                )
            val svc =
                NotificationServiceImpl(
                    settingRepository,
                    deviceTokenRepository,
                    sentRepository,
                    historyRepository,
                    pushSender,
                    styleService,
                    memberService,
                    aiClient,
                    properties,
                    TransactionTemplate(InMemoryTransactionManager()),
                    routineTaskRepository,
                )
            given(memberService.findLanguage(1L)).willReturn(MemberLanguage.EN)
            given(settingRepository.findByMemberId(1L)).willReturn(awakeSetting(memberId = 1L))
            given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
            given(
                deviceTokenRepository.findAllByMemberIdAndPlatformIn(1L, listOf(Platform.ANDROID, Platform.IOS)),
            ).willReturn(listOf(DeviceToken(memberId = 1L, token = "tok-en", platform = Platform.ANDROID)))

            svc.sendNagging(1L, "laundry", 1)

            assertTrue(capturedBody!!.contains("\"language\":\"en\""))
            verify(pushSender).send("tok-en", Platform.ANDROID, "Mom Is Here", "Time to do laundry!", pushData("/routines"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `AI 문구와 푸시는 트랜잭션 밖에서 부르고 이력과 중복 기록은 푸시 전에 쓰기 트랜잭션에서 저장한다`() {
        givenNaggingTarget(awakeSetting(memberId = 1L))
        val calls = mutableListOf<Pair<String, TxState>>()

        proxiedService(calls).sendNagging(1L, "빨래", 1)

        assertEquals(
            listOf("ai" to TxState.NONE, "sent" to TxState.WRITABLE, "history" to TxState.WRITABLE, "push" to TxState.NONE),
            calls,
        )
    }

    @Test
    fun `AI 문구를 만드는 사이 미루거나 끄거나 다른 실행이 보냈으면 기록도 푸시도 하지 않는다`() {
        val changes =
            listOf<(NotificationSetting) -> Unit>(
                { it.enabled = false },
                { it.snoozeUntil = Instant.now().plusSeconds(3600) },
                { given(sentRepository.existsByMemberIdAndDedupKey(anyLong(), anyString())).willReturn(true) },
            )

        changes.forEach { change ->
            val setting = awakeSetting(memberId = 1L)
            givenNaggingTarget(setting)
            val calls = mutableListOf<Pair<String, TxState>>()

            proxiedService(calls, onAi = { change(setting) }).sendNagging(1L, "빨래", 1)

            assertEquals(listOf("ai" to TxState.NONE), calls)
        }
    }

    @Test
    fun `한 기기의 푸시가 예외로 끝나도 던지지 않고 다음 기기로 보낸다`() {
        val push = PushMessage(linkedMapOf("bad" to Platform.IOS, "good" to Platform.ANDROID), "엄빠", "안녕", emptyMap())
        given(pushSender.send("bad", Platform.IOS, "엄빠", "안녕", emptyMap())).willThrow(IllegalStateException("boom"))

        service.sendPush(push)

        verify(pushSender).send("good", Platform.ANDROID, "엄빠", "안녕", emptyMap())
    }

    /** 운영처럼 트랜잭션 프록시로 감싸고, 외부 호출과 저장 때의 트랜잭션 상태를 calls에 남긴다. */
    private fun proxiedService(
        calls: MutableList<Pair<String, TxState>>,
        onAi: () -> Unit = {},
    ): NotificationService {
        val transactionManager = InMemoryTransactionManager()
        given(historyRepository.save(anyHistory())).willAnswer {
            calls += "history" to currentTxState()
            NotificationHistory(memberId = 1L, kind = NotificationKind.CARE, title = "엄빠", body = "빨래", id = 77L)
        }
        given(sentRepository.save(anySent())).willAnswer {
            calls += "sent" to currentTxState()
            it.getArgument(0)
        }
        return transactionalProxy<NotificationService>(
            NotificationServiceImpl(
                settingRepository,
                deviceTokenRepository,
                sentRepository,
                historyRepository,
                mock(PushSender::class.java) {
                    calls += "push" to currentTxState()
                    null
                },
                styleService,
                memberService,
                mock(AiServiceClient::class.java) {
                    calls += "ai" to currentTxState()
                    onAi()
                    null
                },
                properties,
                TransactionTemplate(transactionManager),
                routineTaskRepository,
            ),
            transactionManager,
        )
    }

    /** 테스트를 밤에 돌려도 기본 조용한 시간(23~8시)에 걸리지 않는 설정이다. */
    private fun awakeSetting(
        memberId: Long,
        enabled: Boolean = true,
        careEnabled: Boolean = true,
        familyEnabled: Boolean = true,
        snoozeUntil: Instant? = null,
    ) = NotificationSetting(
        memberId = memberId,
        enabled = enabled,
        careEnabled = careEnabled,
        familyEnabled = familyEnabled,
        snoozeUntil = snoozeUntil,
        quietHoursStart = LocalTime.MIN,
        quietHoursEnd = LocalTime.MIN,
    )

    /** 부른 쪽이 하듯 이력을 저장하고 푸시를 보낸다. */
    private fun sendNotice(
        memberId: Long,
        title: String,
        body: String,
        kind: NotificationKind,
        deepLink: String?,
    ) {
        service.saveNotice(memberId, title, body, kind, deepLink)?.let(service::sendPush)
    }

    private fun givenNaggingTarget(setting: NotificationSetting) {
        given(settingRepository.findByMemberId(1L)).willReturn(setting)
        given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(
            deviceTokenRepository.findAllByMemberIdAndPlatformIn(1L, listOf(Platform.ANDROID, Platform.IOS)),
        ).willReturn(listOf(DeviceToken(memberId = 1L, token = "t", platform = Platform.IOS)))
    }

    // styleService는 AI 요청을 만들 때만 부른다.
    private fun verifyNaggingSkipped() {
        verifyNoInteractions(styleService)
        verify(historyRepository, never()).save(anyHistory())
        verify(sentRepository, never()).save(anySent())
        verifyNoInteractions(pushSender)
    }

    private fun verifyNaggingPushed(activityKey: String) {
        verify(historyRepository).save(anyHistory())
        verify(sentRepository).save(anySent())
        verify(pushSender).send(
            "t",
            Platform.IOS,
            "엄빠",
            buildNaggingMessage(activityKey, NotificationIntensity.MEDIUM),
            pushData("/routines"),
        )
    }

    private fun anyString(): String {
        any(String::class.java)
        return ""
    }

    private fun anyDeviceToken(): DeviceToken {
        any(DeviceToken::class.java)
        return DeviceToken(memberId = 0L, token = "", platform = Platform.IOS)
    }

    private fun anyInstant(): Instant {
        any(Instant::class.java)
        return Instant.EPOCH
    }

    private fun anyHistory(): NotificationHistory {
        any(NotificationHistory::class.java)
        return NotificationHistory(memberId = 0L, kind = NotificationKind.CARE, title = "", body = "")
    }

    private fun anySent(): SentNotification {
        any(SentNotification::class.java)
        return SentNotification(memberId = 0L, dedupKey = "")
    }

    private fun captureHistory(captor: ArgumentCaptor<NotificationHistory>): NotificationHistory {
        captor.capture()
        return NotificationHistory(memberId = 0L, kind = NotificationKind.CARE, title = "", body = "")
    }

    private fun captureSent(captor: ArgumentCaptor<SentNotification>): SentNotification {
        captor.capture()
        return SentNotification(memberId = 0L, dedupKey = "")
    }

    private fun captureInstant(captor: ArgumentCaptor<Instant>): Instant {
        captor.capture()
        return Instant.EPOCH
    }

    private fun pushData(deepLink: String) = mapOf("notificationId" to "77", "deepLink" to deepLink)
}
