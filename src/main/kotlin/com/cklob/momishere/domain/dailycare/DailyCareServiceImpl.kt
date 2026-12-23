package com.cklob.momishere.domain.dailycare

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.bill.BillService
import com.cklob.momishere.domain.bill.isBillReminderDay
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.isCounterpartParent
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.knowhow.family.FindApprovedFamilyRecipesReqDto
import com.cklob.momishere.domain.notification.DeviceTokenRepository
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.Platform
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.domain.notification.saveFamilyNotice
import com.cklob.momishere.domain.notification.saveThenPush
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** 날씨와 푸시를 기다리는 동안 DB 커넥션을 잡지 않도록 클래스에 트랜잭션을 두지 않고 저장만 묶는다. */
@Service
class DailyCareServiceImpl(
    private val dailyNoticeRepository: DailyNoticeRepository,
    private val deviceTokenRepository: DeviceTokenRepository,
    private val notificationService: NotificationService,
    private val memberService: MemberService,
    private val calendarService: CalendarService,
    private val routineService: RoutineService,
    private val billService: BillService,
    private val shoppingService: ShoppingService,
    private val familyRecipeService: FamilyRecipeService,
    private val connectService: ConnectService,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock = Clock.systemDefaultZone(),
) : DailyCareService {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun sendMorning(): Int =
        sendDaily(DailyNoticeKind.MORNING, deepLink = null) { memberId, today, language ->
            val endOfToday = today.plusDays(1).atStartOfDay(clock.zone).toInstant()
            val snapshot = calendarService.getToday(memberId)
            val content =
                MorningContent(
                    // 내일 0시에 시작하는 종일 일정이 오늘 일정에 섞여 온다.
                    events = snapshot.events.filter { it.startAt.isBefore(endOfToday) },
                    tasks = routineService.listRoutines(memberId).filter { it.nextDueAt?.isBefore(endOfToday) == true }.map { it.name },
                    bills = billService.list(memberId).filter { isBillReminderDay(it, today) },
                    weather = snapshot.weather,
                )
            morningMessage(content, today, clock.zone, language)
        }

    override fun sendExpiry(): Int =
        sendDaily(DailyNoticeKind.EXPIRY, deepLink = null) { memberId, today, language ->
            val items = shoppingService.findExpiring(memberId, today, today.plusDays(1))
            if (items.isEmpty()) {
                null
            } else {
                val (dueToday, dueTomorrow) = items.partition { it.expiresOn == today }
                val recipe =
                    familyRecipeService
                        .findApprovedFor(FindApprovedFamilyRecipesReqDto(memberId, items.map { it.name }, limit = 1))
                        .firstOrNull()
                expiryMessage(dueToday.map { it.name }, dueTomorrow.map { it.name }, recipe?.title, language)
            }
        }

    override fun sendWeekly(): Int =
        sendDaily(DailyNoticeKind.WEEKLY, deepLink = "/routines") { memberId, today, language ->
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(clock.zone).toInstant()
            routineService
                .countCompletions(memberId, monday, clock.instant())
                .takeIf { it.isNotEmpty() }
                ?.let { weeklyMessage(it, language) }
        }

    override fun sendWellbeing(memberId: Long): WellbeingResDto {
        val parents = connectService.listConnections(memberId).filter { it.isCounterpartParent() }
        if (parents.isEmpty()) {
            throw ExpectedException("연결된 부모님이 없습니다. 먼저 부모님을 초대해 주세요.", HttpStatus.CONFLICT)
        }
        val parentIds = parents.filter { it.canShareDaily }.map { it.counterpartMemberId }
        if (parentIds.isEmpty()) {
            throw ExpectedException("부모님과 일상 공유가 꺼져 있습니다. 공유를 켠 뒤 다시 보내 주세요.", HttpStatus.CONFLICT)
        }
        val name = memberService.findDisplayName(memberId)
        return transactionTemplate.saveThenPush(notificationService) {
            if (dailyNoticeRepository.claim(memberId, DailyNoticeKind.WELLBEING.name, LocalDate.now(clock)) == 0) {
                WellbeingResDto(sent = false) to emptyList()
            } else {
                WellbeingResDto(sent = true) to
                    parentIds.mapNotNull {
                        val language = memberService.findLanguage(it)
                        notificationService.saveFamilyNotice(it, language, wellbeingMessage(name, language))
                    }
            }
        }
    }

    /** 푸시를 받을 기기가 있는 회원만 본다. 한 회원이 실패해도 나머지는 보낸다. */
    private fun sendDaily(
        kind: DailyNoticeKind,
        deepLink: String?,
        message: (Long, LocalDate, MemberLanguage) -> String?,
    ): Int =
        deviceTokenRepository.findMemberIdsByPlatformIn(listOf(Platform.ANDROID, Platform.IOS)).count { memberId ->
            try {
                sendOne(memberId, kind, deepLink, message)
            } catch (e: Exception) {
                log.warn("Failed to send daily notice kind={} memberId={}", kind, memberId, e)
                false
            }
        }

    private fun sendOne(
        memberId: Long,
        kind: DailyNoticeKind,
        deepLink: String?,
        message: (Long, LocalDate, MemberLanguage) -> String?,
    ): Boolean {
        val today = LocalDate.now(clock)
        if (!notificationService.canSendCare(memberId, clock.instant())) return false
        if (dailyNoticeRepository.existsByMemberIdAndKindAndLastSentOn(memberId, kind, today)) return false
        val language = memberService.findLanguage(memberId)
        val body = message(memberId, today, language) ?: return false
        return transactionTemplate.saveThenPush(notificationService) {
            if (dailyNoticeRepository.claim(memberId, kind.name, today) == 0) {
                false to emptyList<PushMessage>()
            } else {
                val push =
                    notificationService.saveNotice(
                        memberId = memberId,
                        title = defaultNotificationTitle(language),
                        body = body,
                        kind = NotificationKind.CARE,
                        deepLink = deepLink,
                    )
                true to listOfNotNull(push)
            }
        }
    }
}
