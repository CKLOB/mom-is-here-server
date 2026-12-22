package com.cklob.momishere.domain.checkincall

import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.CloneStatus
import com.cklob.momishere.domain.ai.clone.ListClonesReqDto
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.notification.DeviceTokenRepository
import com.cklob.momishere.domain.notification.Platform
import com.cklob.momishere.domain.notification.PushSender
import com.cklob.momishere.domain.notification.VoipPushSender
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

@Service
@Transactional(readOnly = true)
class CheckInCallServiceImpl(
    private val settingRepository: CheckInCallSettingRepository,
    private val checkInCallRepository: CheckInCallRepository,
    private val deviceTokenRepository: DeviceTokenRepository,
    private val pushSender: PushSender,
    private val voipPushSender: VoipPushSender,
    private val cloneService: CloneService,
    private val memberService: MemberService,
    private val properties: CheckInCallProperties,
    private val transactionTemplate: TransactionTemplate,
) : CheckInCallService {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun getSetting(memberId: Long): CheckInCallSettingResDto =
        (settingRepository.findByMemberId(memberId) ?: CheckInCallSetting(memberId = memberId)).toResDto()

    @Transactional
    override fun updateSetting(
        memberId: Long,
        reqDto: UpdateCheckInCallSettingReqDto,
    ): CheckInCallSettingResDto {
        validateCheckInCallSetting(reqDto)
        val setting = settingRepository.findByMemberId(memberId) ?: CheckInCallSetting(memberId = memberId)
        setting.enabled = requireNotNull(reqDto.enabled)
        setting.frequency = requireNotNull(reqDto.frequency)
        setting.preferredWindowStart = requireNotNull(reqDto.preferredWindowStart)
        setting.preferredWindowEnd = requireNotNull(reqDto.preferredWindowEnd)
        setting.quietHoursStart = reqDto.quietHoursStart
        setting.quietHoursEnd = reqDto.quietHoursEnd
        setting.snoozeUntil = reqDto.snoozeUntil
        setting.updatedAt = Instant.now()
        return settingRepository.save(setting).toResDto()
    }

    @Transactional
    override fun decline(
        memberId: Long,
        checkInCallId: Long,
    ): CheckInCallResDto {
        val call = findOwnedCall(checkInCallId, memberId)
        if (call.status != CheckInCallStatus.REQUESTED) {
            throw ExpectedException("응답 대기 중인 안부 전화만 거절할 수 있습니다.", HttpStatus.CONFLICT)
        }
        call.decline()
        return checkInCallRepository.save(call).toResDto()
    }

    @Transactional
    override fun accept(
        memberId: Long,
        checkInCallId: Long,
        aiCallId: Long,
    ): CheckInCallResDto {
        val call = findOwnedCall(checkInCallId, memberId)
        if (call.status != CheckInCallStatus.REQUESTED) {
            throw ExpectedException("응답 대기 중인 안부 전화만 수락할 수 있습니다.", HttpStatus.CONFLICT)
        }
        call.accept(aiCallId)
        return checkInCallRepository.save(call).toResDto()
    }

    // 푸시 발송을 기다리는 동안 DB 트랜잭션을 잡지 않는다. 기록은 saveRequestedCall이 회원마다 먼저 커밋한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun dispatchDueCheckInCalls(clock: Clock): Int {
        val zoneId = clock.zone
        var dispatchedCount = 0

        settingRepository.findAllByEnabledTrue().forEach { setting ->
            // 앞 회원의 발송이 오래 걸려도 울림 시간이 줄지 않도록 회원마다 현재 시각을 다시 읽는다.
            val now = clock.instant()
            val today = now.atZone(zoneId).toLocalDate()
            try {
                val alreadyCalledToday = checkInCallRepository.existsByMemberIdAndScheduledDate(setting.memberId, today)
                val lastScheduledDate =
                    if (alreadyCalledToday) {
                        today
                    } else {
                        checkInCallRepository.findTopByMemberIdOrderByScheduledAtDesc(setting.memberId)?.scheduledDate
                    }
                if (!isCheckInCallDue(setting, now, zoneId, lastScheduledDate, alreadyCalledToday)) {
                    return@forEach
                }

                val tokens = deviceTokenRepository.findAllByMemberIdAndPlatformIn(setting.memberId, CALL_PUSH_PLATFORMS)
                if (tokens.isEmpty()) {
                    return@forEach
                }

                val saved = saveRequestedCall(setting.memberId, today, now)
                val callerName = resolveCallerName(setting.memberId)
                val payload =
                    mapOf(
                        "type" to CHECK_IN_CALL_PUSH_TYPE,
                        "checkInCallId" to requireNotNull(saved.id).toString(),
                        "callerName" to callerName,
                    )
                val expirationEpochSeconds = now.epochSecond + properties.ringTimeoutSeconds.coerceAtLeast(1L)

                tokens.forEach { deviceToken ->
                    when (deviceToken.platform) {
                        Platform.IOS_VOIP -> voipPushSender.sendVoip(deviceToken.token, payload, expirationEpochSeconds)
                        Platform.ANDROID -> pushSender.sendData(deviceToken.token, Platform.ANDROID, payload)
                        Platform.IOS -> Unit
                    }
                }
                dispatchedCount++
                log.info(
                    "Dispatched check-in call checkInCallId={} memberId={} callerName={} tokens={}",
                    saved.id,
                    setting.memberId,
                    callerName,
                    tokens.size,
                )
            } catch (e: DataIntegrityViolationException) {
                log.info("Skipping duplicate check-in call for memberId={} on {}", setting.memberId, today)
            } catch (e: Exception) {
                log.warn("Failed to dispatch check-in call for memberId={}", setting.memberId, e)
            }
        }
        return dispatchedCount
    }

    private fun saveRequestedCall(
        memberId: Long,
        today: LocalDate,
        now: Instant,
    ): CheckInCall =
        requireNotNull(
            transactionTemplate.execute {
                checkInCallRepository.save(
                    CheckInCall(
                        memberId = memberId,
                        scheduledDate = today,
                        scheduledAt = now,
                        status = CheckInCallStatus.REQUESTED,
                    ),
                )
            },
        )

    @Transactional
    override fun markMissedCheckInCalls(now: Instant): Int {
        val timeoutSeconds = properties.ringTimeoutSeconds.coerceAtLeast(1L)
        val cutoff = now.minusSeconds(timeoutSeconds)
        val timedOut = checkInCallRepository.findAllByStatusAndScheduledAtLessThanEqual(CheckInCallStatus.REQUESTED, cutoff)
        timedOut.forEach { it.markMissed(now) }
        if (timedOut.isNotEmpty()) {
            log.info("Marked {} check-in calls as MISSED (timeout={}s)", timedOut.size, timeoutSeconds)
        }
        return timedOut.size
    }

    private fun resolveCallerName(memberId: Long): String {
        val language = memberService.findLanguage(memberId)
        val childClones =
            try {
                cloneService.list(ListClonesReqDto(memberId)).filter { it.childMemberId == memberId }
            } catch (e: Exception) {
                log.warn("Failed to resolve callerName from clones for memberId={}", memberId, e)
                emptyList()
            }
        val preferred = childClones.firstOrNull { it.status == CloneStatus.ACTIVE } ?: childClones.firstOrNull()
        return callerNameFor(preferred?.parentLabel, language)
    }

    private fun findOwnedCall(
        checkInCallId: Long,
        memberId: Long,
    ): CheckInCall =
        checkInCallRepository.findByIdAndMemberId(checkInCallId, memberId)
            ?: throw ExpectedException("안부 전화 요청을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)

    companion object {
        const val CHECK_IN_CALL_PUSH_TYPE = "CHECK_IN_CALL"
        const val DEFAULT_CALLER_NAME = "엄마"
        val CALL_PUSH_PLATFORMS = listOf(Platform.IOS_VOIP, Platform.ANDROID)

        fun callerNameFor(
            parentLabel: ParentLabel?,
            language: MemberLanguage = MemberLanguage.KO,
        ): String =
            when (parentLabel) {
                ParentLabel.DAD ->
                    when (language) {
                        MemberLanguage.KO -> "아빠"
                        MemberLanguage.EN -> "Dad"
                        MemberLanguage.JA -> "お父さん"
                    }
                ParentLabel.MOM, null ->
                    when (language) {
                        MemberLanguage.KO -> DEFAULT_CALLER_NAME
                        MemberLanguage.EN -> "Mom"
                        MemberLanguage.JA -> "お母さん"
                    }
            }
    }
}
