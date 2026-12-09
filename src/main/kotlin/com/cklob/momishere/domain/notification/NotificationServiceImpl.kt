package com.cklob.momishere.domain.notification

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Service
@Transactional(readOnly = true)
class NotificationServiceImpl(
    private val notificationSettingRepository: NotificationSettingRepository,
    private val deviceTokenRepository: DeviceTokenRepository,
    private val sentNotificationRepository: SentNotificationRepository,
    private val pushSender: PushSender,
) : NotificationService {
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
        deviceTokenRepository.findByToken(reqDto.token)?.let { deviceTokenRepository.delete(it) }
        deviceTokenRepository.save(DeviceToken(memberId = memberId, token = reqDto.token, platform = reqDto.platform))
    }

    @Transactional
    override fun sendNagging(
        memberId: Long,
        activityKey: String,
    ) {
        val setting = findOrCreateSetting(memberId)
        val now = Instant.now()
        if (!setting.enabled) return
        if (setting.snoozeUntil?.isAfter(now) == true) return
        if (isWithinQuietHours(LocalTime.now(ZoneId.systemDefault()), setting.quietHoursStart, setting.quietHoursEnd)) return

        val dedupKey = "$activityKey:${LocalDate.now(ZoneId.systemDefault())}"
        if (sentNotificationRepository.existsByMemberIdAndDedupKey(memberId, dedupKey)) return

        val startOfToday = LocalDate.now(ZoneId.systemDefault()).atStartOfDay(ZoneId.systemDefault()).toInstant()
        if (sentNotificationRepository.countByMemberIdAndSentAtAfter(memberId, startOfToday) >= dailyLimitFor(setting.intensity)) return

        val message = buildNaggingMessage(activityKey, setting.intensity)
        deviceTokenRepository.findAllByMemberId(memberId).forEach {
            pushSender.send(it.token, it.platform, "엄빠", message)
        }
        sentNotificationRepository.save(SentNotification(memberId = memberId, dedupKey = dedupKey, sentAt = now))
    }

    // ponytail: 끄기만 따르고 조용한 시간·일일 한도는 잔소리에만 건다. 질문·답변 알림도 막아야 하면 그때 넣는다.
    override fun sendNotice(
        memberId: Long,
        title: String,
        body: String,
    ) {
        if (notificationSettingRepository.findByMemberId(memberId)?.enabled == false) return
        deviceTokenRepository.findAllByMemberId(memberId).forEach { pushSender.send(it.token, it.platform, title, body) }
    }

    private fun findOrCreateSetting(memberId: Long): NotificationSetting =
        notificationSettingRepository.findByMemberId(memberId)
            ?: notificationSettingRepository.save(NotificationSetting(memberId = memberId))
}
