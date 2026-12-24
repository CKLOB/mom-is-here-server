package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.routine.ROUTINE_ACTIVITY_KEY_PREFIX
import com.cklob.momishere.domain.routine.RoutineTaskRepository
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.NagRequest
import com.cklob.momishere.global.ai.client.models.NagResponse
import com.cklob.momishere.global.ai.client.models.NagSituation
import com.cklob.momishere.global.ai.withLanguage
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@Service
@Transactional(readOnly = true)
class NotificationServiceImpl(
    private val notificationSettingRepository: NotificationSettingRepository,
    private val deviceTokenRepository: DeviceTokenRepository,
    private val sentNotificationRepository: SentNotificationRepository,
    private val notificationHistoryRepository: NotificationHistoryRepository,
    private val pushSender: PushSender,
    private val aiStyleService: AiStyleService,
    private val memberService: MemberService,
    private val aiServiceClient: AiServiceClient,
    private val notificationProperties: NotificationProperties,
    private val transactionTemplate: TransactionTemplate,
    private val routineTaskRepository: RoutineTaskRepository,
) : NotificationService {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun getSetting(memberId: Long): NotificationSettingResDto =
        (notificationSettingRepository.findByMemberId(memberId) ?: NotificationSetting(memberId = memberId)).toResDto()

    @Transactional
    override fun updateSetting(
        memberId: Long,
        reqDto: UpdateNotificationSettingReqDto,
    ): NotificationSettingResDto {
        val setting = findOrCreateSetting(memberId)
        setting.enabled = reqDto.enabled
        setting.intensity = reqDto.intensity
        setting.quietHoursStart = reqDto.quietHoursStart
        setting.quietHoursEnd = reqDto.quietHoursEnd
        reqDto.careEnabled?.let { setting.careEnabled = it }
        reqDto.familyEnabled?.let { setting.familyEnabled = it }
        reqDto.eventReminderEnabled?.let { setting.eventReminderEnabled = it }
        reqDto.wakeUpProposalEnabled?.let { setting.wakeUpProposalEnabled = it }
        setting.updatedAt = Instant.now()
        return notificationSettingRepository.save(setting).toResDto()
    }

    @Transactional
    override fun snooze(
        memberId: Long,
        minutes: Int,
    ): NotificationSettingResDto {
        val setting = findOrCreateSetting(memberId)
        setting.snoozeUntil = Instant.now().plusSeconds(minutes * 60L)
        setting.updatedAt = Instant.now()
        return notificationSettingRepository.save(setting).toResDto()
    }

    @Transactional
    override fun registerDeviceToken(
        memberId: Long,
        reqDto: RegisterDeviceTokenReqDto,
    ) {
        val existing = deviceTokenRepository.findByToken(reqDto.token)
        if (existing != null) {
            existing.memberId = memberId
            existing.platform = reqDto.platform
            existing.registeredAt = Instant.now()
            deviceTokenRepository.save(existing)
        } else {
            deviceTokenRepository.save(
                DeviceToken(memberId = memberId, token = reqDto.token, platform = reqDto.platform),
            )
        }
    }

    @Transactional
    override fun deleteDeviceToken(
        memberId: Long,
        token: String,
    ) {
        deviceTokenRepository
            .findByToken(token)
            ?.takeIf { it.memberId == memberId }
            ?.let { deviceTokenRepository.delete(it) }
    }

    // AI 문구 생성과 푸시 동안 DB 커넥션을 잡지 않는다. 기록을 먼저 커밋해, 푸시한 뒤 기록에 실패해 다음 실행이 또 보내는 일이 없게 한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun sendNagging(
        memberId: Long,
        activityKey: String,
        overdueDays: Int,
    ) {
        // ROUTINE:{id} 키는 내부 식별자라 그대로 보내면 안 된다. 루틴을 찾지 못하면 아무것도 쓰지 않고 끝낸다.
        val taskName = resolveTaskName(memberId, activityKey) ?: return
        val now = Instant.now()
        val dedupKey = "$activityKey:${LocalDate.now(ZoneId.systemDefault())}"
        val intensity = transactionTemplate.execute { findSettingToNag(memberId, dedupKey, now)?.intensity } ?: return

        val language = memberService.findLanguage(memberId)
        val message = nagMessage(memberId, taskName, overdueDays, intensity, language)
        val push =
            transactionTemplate.execute {
                // 문구를 만드는 사이 알림을 껐거나 미뤘거나 다른 실행이 먼저 보냈으면 기록 없이 끝낸다.
                findSettingToNag(memberId, dedupKey, now)?.let { setting ->
                    sentNotificationRepository.save(SentNotification(memberId = memberId, dedupKey = dedupKey, sentAt = now))
                    saveHistory(
                        setting,
                        NotificationHistory(
                            memberId = memberId,
                            kind = NotificationKind.CARE,
                            title = defaultNotificationTitle(language),
                            body = message,
                            deepLink = NAGGING_DEEP_LINK,
                            createdAt = now,
                        ),
                    )
                }
            }
        push?.let(::sendPush)
    }

    /** 지금 잔소리를 보내도 되면 설정을, 아니면 null을 돌려준다. */
    private fun findSettingToNag(
        memberId: Long,
        dedupKey: String,
        now: Instant,
    ): NotificationSetting? {
        val setting = findOrCreateSetting(memberId)
        if (!setting.enabled) return null
        // 중복 키를 남기면 오늘 다시 보내지 못한다. 기록 없이 넘겨 다음 실행이 보내게 한다. 종류를 끈 회원은 미룰 푸시가 없어 이력만 남긴다.
        if (setting.careEnabled && isPaused(setting, now)) return null

        if (sentNotificationRepository.existsByMemberIdAndDedupKey(memberId, dedupKey)) return null

        val startOfToday = LocalDate.now(ZoneId.systemDefault()).atStartOfDay(ZoneId.systemDefault()).toInstant()
        if (sentNotificationRepository.countByMemberIdAndSentAtAfter(memberId, startOfToday) >=
            dailyLimitFor(setting.intensity)
        ) {
            return null
        }
        return setting
    }

    @Transactional
    override fun saveNotice(
        memberId: Long,
        title: String,
        body: String,
        kind: NotificationKind,
        deepLink: String?,
    ): PushMessage? {
        val setting = notificationSettingRepository.findByMemberId(memberId)
        if (setting?.enabled == false) return null
        return saveHistory(
            setting,
            NotificationHistory(memberId = memberId, kind = kind, title = title, body = body, deepLink = deepLink),
        )
    }

    // 이력은 이미 커밋됐다. 던지면 부른 쪽 요청이 저장된 채 실패로 끝나 다시 저장될 수 있으므로 기기마다 로그만 남긴다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun sendPush(push: PushMessage) {
        push.targets.forEach { (token, platform) ->
            try {
                pushSender.send(token, platform, push.title, push.body, push.data)
            } catch (e: Exception) {
                log.warn("Failed to send push platform={} notificationId={}", platform, push.data["notificationId"], e)
            }
        }
    }

    override fun canSendCare(
        memberId: Long,
        now: Instant,
    ): Boolean {
        val setting = notificationSettingRepository.findByMemberId(memberId) ?: NotificationSetting(memberId = memberId)
        return setting.enabled && !isPushSuppressed(memberId, setting, NotificationKind.CARE, now)
    }

    override fun canSendEventReminder(
        memberId: Long,
        dedupKey: String,
        now: Instant,
    ): Boolean = canSendOnce(memberId, dedupKey, now) { it.eventReminderEnabled }

    @Transactional
    override fun saveEventReminder(
        memberId: Long,
        dedupKey: String,
        title: String,
        body: String,
        now: Instant,
    ): PushMessage? =
        if (canSendEventReminder(memberId, dedupKey, now)) saveOnce(memberId, dedupKey, title, body, deepLink = null, now) else null

    override fun findWakeUpProposalMemberIds(): List<Long> = notificationSettingRepository.findWakeUpProposalMemberIds()

    override fun canSendWakeUpProposal(
        memberId: Long,
        dedupKey: String,
        now: Instant,
    ): Boolean = canSendOnce(memberId, dedupKey, now) { it.wakeUpProposalEnabled }

    @Transactional
    override fun saveWakeUpProposal(
        memberId: Long,
        dedupKey: String,
        title: String,
        body: String,
        deepLink: String,
        now: Instant,
    ): PushMessage? = if (canSendWakeUpProposal(memberId, dedupKey, now)) saveOnce(memberId, dedupKey, title, body, deepLink, now) else null

    /** 생활 알림을 받을 수 있고, 이 종류([isOn])를 켰고, 같은 키로 보낸 적이 없고, 잔소리와 함께 세는 하루 한도가 남았는지. */
    private fun canSendOnce(
        memberId: Long,
        dedupKey: String,
        now: Instant,
        isOn: (NotificationSetting) -> Boolean,
    ): Boolean {
        val setting = notificationSettingRepository.findByMemberId(memberId) ?: NotificationSetting(memberId = memberId)
        if (!setting.enabled || !isOn(setting)) return false
        if (isPushSuppressed(memberId, setting, NotificationKind.CARE, now)) return false
        if (sentNotificationRepository.existsByMemberIdAndDedupKey(memberId, dedupKey)) return false
        val startOfToday = now.atZone(ZoneId.systemDefault()).truncatedTo(ChronoUnit.DAYS).toInstant()
        return sentNotificationRepository.countByMemberIdAndSentAtAfter(memberId, startOfToday) < dailyLimitFor(setting.intensity)
    }

    private fun saveOnce(
        memberId: Long,
        dedupKey: String,
        title: String,
        body: String,
        deepLink: String?,
        now: Instant,
    ): PushMessage? {
        sentNotificationRepository.save(SentNotification(memberId = memberId, dedupKey = dedupKey, sentAt = now))
        return saveHistory(
            notificationSettingRepository.findByMemberId(memberId),
            NotificationHistory(
                memberId = memberId,
                kind = NotificationKind.CARE,
                title = title,
                body = body,
                deepLink = deepLink,
                createdAt = now,
            ),
        )
    }

    override fun isPaused(
        memberId: Long,
        now: Instant,
    ): Boolean = isPaused(notificationSettingRepository.findByMemberId(memberId) ?: NotificationSetting(memberId = memberId), now)

    override fun listNotifications(
        memberId: Long,
        reqDto: QueryNotificationHistoryReqDto,
    ): NotificationHistoryListResDto {
        val pageable = PageRequest.of(0, reqDto.size + 1)
        val fetched =
            if (reqDto.cursor == null) {
                notificationHistoryRepository.findAllByMemberIdOrderByIdDesc(memberId, pageable)
            } else {
                notificationHistoryRepository.findAllByMemberIdAndIdLessThanOrderByIdDesc(memberId, reqDto.cursor, pageable)
            }
        val hasNext = fetched.size > reqDto.size
        val items = fetched.take(reqDto.size).map { it.toResDto() }
        val nextCursor = if (hasNext) items.lastOrNull()?.id else null
        return NotificationHistoryListResDto(
            items = items,
            nextCursor = nextCursor,
            hasNext = hasNext,
        )
    }

    override fun getUnreadCount(memberId: Long): UnreadNotificationCountResDto =
        UnreadNotificationCountResDto(
            unreadCount = notificationHistoryRepository.countByMemberIdAndReadAtIsNull(memberId),
        )

    @Transactional
    override fun markAsRead(
        memberId: Long,
        notificationId: Long,
    ): NotificationHistoryResDto {
        val history =
            notificationHistoryRepository.findByIdAndMemberId(notificationId, memberId)
                ?: throw ExpectedException("존재하지 않는 알림입니다.", HttpStatus.NOT_FOUND)
        if (history.readAt == null) {
            history.readAt = Instant.now()
            notificationHistoryRepository.save(history)
        }
        return history.toResDto()
    }

    @Transactional
    override fun markAllAsRead(memberId: Long): ReadAllNotificationsResDto =
        ReadAllNotificationsResDto(
            updatedCount = notificationHistoryRepository.markAllAsRead(memberId, Instant.now()),
        )

    @Transactional
    override fun deleteExpiredHistories(): Int {
        val retentionDays = notificationProperties.historyRetentionDays.coerceAtLeast(1)
        val cutoff = Instant.now().minus(retentionDays, ChronoUnit.DAYS)
        val deleted = notificationHistoryRepository.deleteAllByCreatedAtBefore(cutoff)
        if (deleted > 0) {
            log.info("Deleted {} expired notification histories older than {} days", deleted, retentionDays)
        }
        return deleted
    }

    /** 이력을 저장하고 커밋 뒤에 보낼 푸시를 돌려준다. 푸시를 생략해야 하면 null이다. */
    private fun saveHistory(
        setting: NotificationSetting?,
        unsaved: NotificationHistory,
    ): PushMessage? {
        val history = notificationHistoryRepository.save(unsaved)
        if (isPushSuppressed(history.memberId, setting, history.kind, history.createdAt)) return null
        val data =
            buildMap {
                put("notificationId", history.id!!.toString())
                history.deepLink?.let { put("deepLink", it) }
            }
        val targets =
            deviceTokenRepository
                .findAllByMemberIdAndPlatformIn(history.memberId, STANDARD_PUSH_PLATFORMS)
                .associate { it.token to it.platform }
        return PushMessage(targets = targets, title = history.title, body = history.body, data = data)
    }

    private fun isPushSuppressed(
        memberId: Long,
        setting: NotificationSetting?,
        kind: NotificationKind,
        now: Instant,
    ): Boolean {
        val effective = setting ?: NotificationSetting(memberId = memberId)
        return !isKindEnabled(effective, kind) || isPaused(effective, now)
    }

    // 시각은 now로만 판단한다. 문구를 만드는 사이 조용한 시간이 시작돼도 중복 키만 남고 푸시가 빠지는 일이 없다.
    private fun isPaused(
        setting: NotificationSetting,
        now: Instant,
    ): Boolean =
        setting.snoozeUntil?.isAfter(now) == true ||
            isWithinQuietHours(
                LocalTime.ofInstant(now, ZoneId.systemDefault()),
                setting.effectiveQuietHoursStart,
                setting.effectiveQuietHoursEnd,
            )

    private fun isKindEnabled(
        setting: NotificationSetting,
        kind: NotificationKind,
    ): Boolean =
        when (kind) {
            NotificationKind.CARE -> setting.careEnabled
            NotificationKind.FAMILY -> setting.familyEnabled
            NotificationKind.AI, NotificationKind.ROUTINE -> true
        }

    /** ROUTINE:{id} 키는 회원이 소유한 루틴 이름으로 바꾼다. 다른 키는 그대로 돌려준다. 루틴을 찾지 못하면 null이다. */
    private fun resolveTaskName(
        memberId: Long,
        activityKey: String,
    ): String? {
        if (!activityKey.startsWith(ROUTINE_ACTIVITY_KEY_PREFIX)) return activityKey
        val routineId = activityKey.removePrefix(ROUTINE_ACTIVITY_KEY_PREFIX).toLongOrNull() ?: return null
        return routineTaskRepository.findByIdAndMemberId(routineId, memberId)?.name
    }

    // 조용한 시간·일일 한도는 위에서 이미 판단했다. AI 서비스가 실패해도 템플릿 문구로 보낸다 (ADR 0015 §3).
    private fun nagMessage(
        memberId: Long,
        taskName: String,
        overdueDays: Int,
        intensity: NotificationIntensity,
        language: MemberLanguage,
    ): String {
        val fallback = buildNaggingMessage(taskName, intensity, language)
        return try {
            val request =
                NagRequest(
                    situation = NagSituation(task = taskName.take(100), overdueDays = overdueDays.coerceIn(0, 365)),
                    style = aiStyleService.get(GetAiStyleReqDto(memberId)).style.toNagStyle(),
                    intensity = intensity.toNagIntensity(),
                )
            aiServiceClient
                .call(memberId, AI_READ_TIMEOUT) {
                    it
                        .post()
                        .uri("/v1/nags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(withLanguage(request, language))
                        .retrieve()
                        .body(NagResponse::class.java)
                }?.text
                ?.ifBlank { fallback }
                ?: fallback
        } catch (e: Exception) {
            log.warn("AI nag failed, using template memberId={}", memberId, e)
            fallback
        }
    }

    // 설정 행이 없는 회원이 연달아 저장해도 유일 제약에 걸려 실패하지 않도록, 없을 때만 upsert로 기본값 행을 만들고 다시 읽는다.
    private fun findOrCreateSetting(memberId: Long): NotificationSetting {
        notificationSettingRepository.findByMemberId(memberId)?.let { return it }
        notificationSettingRepository.insertDefaultIfAbsent(memberId)
        return requireNotNull(notificationSettingRepository.findByMemberId(memberId))
    }

    private companion object {
        const val NAGGING_DEEP_LINK = "/routines"
        val STANDARD_PUSH_PLATFORMS = listOf(Platform.ANDROID, Platform.IOS)

        // 매시 스케줄러가 회원 수만큼 밀리지 않게 짧게 기다리고 템플릿 문구로 대체한다.
        val AI_READ_TIMEOUT: Duration = Duration.ofSeconds(10)
    }
}
