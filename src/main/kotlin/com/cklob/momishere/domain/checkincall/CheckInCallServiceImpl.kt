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
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.domain.notification.saveThenPush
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
    private val notificationService: NotificationService,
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
        val setting = findOrCreateSetting(memberId)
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
        val now = Instant.now()
        if (!call.canAccept(now, properties.lateAcceptSeconds)) {
            throw ExpectedException("응답 대기 중이거나 방금 놓친 안부 전화만 수락할 수 있습니다.", HttpStatus.CONFLICT)
        }
        call.accept(aiCallId, now)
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
                // 알림 설정의 조용한 시간과 '오늘 그만'도 지킨다. 선호 시간대가 남아 있으면 끝난 뒤 건다
                if (notificationService.isPaused(setting.memberId, now)) {
                    return@forEach
                }

                val tokens = deviceTokenRepository.findAllByMemberIdAndPlatformIn(setting.memberId, CALL_PUSH_PLATFORMS)
                if (tokens.isEmpty()) {
                    return@forEach
                }

                val saved = saveRequestedCall(setting.memberId, today, now)
                sendCallPush(saved, tokens)
                dispatchedCount++
            } catch (e: DataIntegrityViolationException) {
                log.info("Skipping duplicate check-in call for memberId={} on {}", setting.memberId, today)
            } catch (e: Exception) {
                log.warn("Failed to dispatch check-in call for memberId={}", setting.memberId, e)
            }
        }
        return dispatchedCount
    }

    // 정기 발신과 같이 푸시 발송을 기다리는 동안 DB 트랜잭션을 잡지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun dispatchTestCheckInCall(
        memberId: Long,
        clock: Clock,
    ): CheckInCallResDto {
        if (memberId !in properties.testMemberIds) {
            throw ExpectedException("요청한 기능을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        }
        val tokens = deviceTokenRepository.findAllByMemberIdAndPlatformIn(memberId, CALL_PUSH_PLATFORMS)
        if (tokens.isEmpty()) {
            throw ExpectedException("안부 전화를 받을 기기가 없습니다. 앱에서 전화용 토큰을 먼저 등록해 주세요.", HttpStatus.CONFLICT)
        }

        val now = clock.instant()
        val today = now.atZone(clock.zone).toLocalDate()
        val saved =
            try {
                requireNotNull(
                    transactionTemplate.execute {
                        deleteFinishedCall(memberId, today, now)
                        saveRequestedCall(memberId, today, now)
                    },
                )
            } catch (e: DataIntegrityViolationException) {
                // 정기 발신이나 다른 테스트 발신이 같은 순간에 먼저 저장했다.
                log.info("Skipping duplicate test check-in call for memberId={} on {}", memberId, today)
                throw alreadyRinging()
            }
        sendCallPush(saved, tokens)
        return saved.toResDto()
    }

    private fun deleteFinishedCall(
        memberId: Long,
        today: LocalDate,
        now: Instant,
    ) {
        val existing = checkInCallRepository.findLockedByMemberIdAndScheduledDate(memberId, today) ?: return
        if (existing.status == CheckInCallStatus.REQUESTED && existing.scheduledAt.isAfter(ringCutoff(now))) {
            throw alreadyRinging()
        }
        checkInCallRepository.delete(existing)
        // IDENTITY INSERT는 바로 나가므로 DELETE를 먼저 보내지 않으면 (member_id, scheduled_date) 유일 제약에 걸린다.
        checkInCallRepository.flush()
    }

    private fun alreadyRinging() = ExpectedException("이미 울리는 중인 안부 전화가 있습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.CONFLICT)

    // 설정 행이 없는 회원이 연달아 저장해도 유일 제약에 걸려 실패하지 않도록, 없을 때만 upsert로 기본값 행을 만들고 다시 읽는다.
    private fun findOrCreateSetting(memberId: Long): CheckInCallSetting {
        settingRepository.findByMemberId(memberId)?.let { return it }
        settingRepository.insertDefaultIfAbsent(memberId)
        return requireNotNull(settingRepository.findByMemberId(memberId))
    }

    private fun sendCallPush(
        call: CheckInCall,
        tokens: List<DeviceToken>,
    ) {
        val callerName = resolveCallerName(call.memberId)
        val payload =
            mapOf(
                "type" to CHECK_IN_CALL_PUSH_TYPE,
                "checkInCallId" to requireNotNull(call.id).toString(),
                "callerName" to callerName,
            )
        val expirationEpochSeconds = call.scheduledAt.epochSecond + ringTimeoutSeconds()

        tokens.forEach { deviceToken ->
            when (deviceToken.platform) {
                Platform.IOS_VOIP -> voipPushSender.sendVoip(deviceToken.token, payload, expirationEpochSeconds)
                Platform.ANDROID -> pushSender.sendData(deviceToken.token, Platform.ANDROID, payload, ringTimeoutSeconds())
                Platform.IOS -> Unit
            }
        }
        log.info(
            "Dispatched check-in call checkInCallId={} memberId={} callerName={} tokens={}",
            call.id,
            call.memberId,
            callerName,
            tokens.size,
        )
    }

    private fun ringTimeoutSeconds(): Long = properties.ringTimeoutSeconds.coerceAtLeast(1L)

    /** 이 시각이나 그 전에 건 전화는 울림 시간이 끝났다. */
    private fun ringCutoff(now: Instant): Instant = now.minusSeconds(ringTimeoutSeconds())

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

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun markMissedCheckInCalls(now: Instant): Int =
        transactionTemplate.saveThenPush(notificationService) {
            val missed = markMissed(now)
            missed.size to
                missed.mapNotNull {
                    val language = memberService.findLanguage(it.memberId)
                    notificationService.saveNotice(
                        memberId = it.memberId,
                        title = defaultNotificationTitle(language),
                        body = missedCallMessage(language),
                        kind = NotificationKind.AI,
                    )
                }
        }

    private fun markMissed(now: Instant): List<CheckInCall> {
        val timedOut =
            checkInCallRepository.findLockedAllByStatusAndScheduledAtLessThanEqual(CheckInCallStatus.REQUESTED, ringCutoff(now))
        timedOut.forEach { it.markMissed(now) }
        if (timedOut.isNotEmpty()) {
            log.info("Marked {} check-in calls as MISSED (timeout={}s)", timedOut.size, ringTimeoutSeconds())
        }
        return timedOut
    }

    private fun resolveCallerName(memberId: Long): String {
        val language = memberService.findLanguage(memberId)
        return callerNameFor(preferredClone(memberId)?.parentLabel, language)
    }

    override fun findCaller(memberId: Long): CheckInCaller {
        val clone = preferredClone(memberId)
        return CheckInCaller(clone?.parentLabel ?: ParentLabel.MOM, clone?.takeIf { it.isUsable() })
    }

    private fun preferredClone(memberId: Long): CloneResDto? {
        val childClones =
            try {
                cloneService.list(ListClonesReqDto(memberId)).filter { it.childMemberId == memberId }
            } catch (e: Exception) {
                log.warn("Failed to resolve callerName from clones for memberId={}", memberId, e)
                emptyList()
            }
        return childClones.firstOrNull { it.isUsable() } ?: childClones.firstOrNull()
    }

    private fun CloneResDto.isUsable() = status == CloneStatus.ACTIVE && enabled

    private fun findOwnedCall(
        checkInCallId: Long,
        memberId: Long,
    ): CheckInCall =
        checkInCallRepository.findLockedByIdAndMemberId(checkInCallId, memberId)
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
