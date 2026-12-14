package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.apis.NagsApi
import com.cklob.momishere.global.ai.client.models.NagRequest
import com.cklob.momishere.global.ai.client.models.NagSituation
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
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
    private val aiStyleService: AiStyleService,
    private val aiServiceClient: AiServiceClient,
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
        overdueDays: Int,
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

        val message = nagMessage(memberId, activityKey, overdueDays, setting.intensity)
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

    // 조용한 시간·일일 한도는 위에서 이미 판단했다. AI 서비스가 실패해도 템플릿 문구로 보낸다 (ADR 0015 §3).
    // ponytail: 트랜잭션 안에서 부른다. AI 응답 지연이 잦으면 문구를 먼저 만들고 저장만 트랜잭션에 넣는다.
    private fun nagMessage(
        memberId: Long,
        activityKey: String,
        overdueDays: Int,
        intensity: NotificationIntensity,
    ): String {
        val fallback = buildNaggingMessage(activityKey, intensity)
        return try {
            val request =
                NagRequest(
                    situation = NagSituation(task = activityKey.take(100), overdueDays = overdueDays.coerceIn(0, 365)),
                    style = aiStyleService.get(GetAiStyleReqDto(memberId)).style.toNagStyle(),
                    intensity = intensity.toNagIntensity(),
                )
            aiServiceClient.call(memberId, AI_READ_TIMEOUT) { NagsApi(it).createNagV1NagsPost(request) }.text.ifBlank { fallback }
        } catch (e: Exception) {
            log.warn("AI nag failed, using template memberId={}", memberId, e)
            fallback
        }
    }

    private fun findOrCreateSetting(memberId: Long): NotificationSetting =
        notificationSettingRepository.findByMemberId(memberId)
            ?: notificationSettingRepository.save(NotificationSetting(memberId = memberId))

    private companion object {
        // 매시 스케줄러가 회원 수만큼 밀리지 않게 짧게 기다리고 템플릿 문구로 대체한다.
        val AI_READ_TIMEOUT: Duration = Duration.ofSeconds(10)
    }
}
