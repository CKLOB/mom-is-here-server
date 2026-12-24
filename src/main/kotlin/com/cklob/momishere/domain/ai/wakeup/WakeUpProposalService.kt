package com.cklob.momishere.domain.ai.wakeup

import com.cklob.momishere.domain.ai.action.ActionCommand
import com.cklob.momishere.domain.ai.action.ActionKind
import com.cklob.momishere.domain.ai.action.ActionResult
import com.cklob.momishere.domain.ai.action.ActionStatus
import com.cklob.momishere.domain.ai.action.AiAction
import com.cklob.momishere.domain.ai.action.AiActionRepository
import com.cklob.momishere.domain.ai.action.AiActionService
import com.cklob.momishere.domain.ai.action.AiActionState
import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.action.nowMillis
import com.cklob.momishere.domain.ai.action.toKstTime
import com.cklob.momishere.domain.ai.context.KST
import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.calendar.CalendarEventResDto
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.domain.notification.saveThenPush
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.UUID

private val PROPOSAL_RETENTION: Duration = Duration.ofDays(1)
private const val CLOSED = "이미 답했거나, 일정이 바뀌었거나, 시간이 지나서 이 제안은 쓸 수 없어요."

/**
 * 저녁에 내일 일정을 보고 깨워줄지 먼저 묻는다 (docs/spec/wake-up-proposal.md, ADR 0030).
 * 수락하기 전에는 알람을 맞추지 않고, 수락하면 [AiActionService]가 말로 시킨 알람과 똑같이 폰에 맡긴다.
 */
@Service
class WakeUpProposalService(
    private val proposalRepository: WakeUpProposalRepository,
    private val actionRepository: AiActionRepository,
    private val aiActionService: AiActionService,
    private val calendarService: CalendarService,
    private val notificationService: NotificationService,
    private val memberService: MemberService,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 제안을 켠 회원마다 내일의 첫 일정을 보고 하루 한 번 묻는다. 한 회원이 실패해도 나머지에게는 묻는다. */
    fun proposeAll() {
        proposalRepository.deleteAllByWakeAtBefore(now() - PROPOSAL_RETENTION)
        if (!aiActionService.isDeviceEnabled()) return
        notificationService.findWakeUpProposalMemberIds().forEach {
            try {
                propose(it)
            } catch (e: Exception) {
                // DB 오류 메시지에는 일정 제목이 들어 있을 수 있어 예외 종류만 적는다.
                log.warn("Failed to propose wake-up memberId={} error={}", it, e.javaClass.simpleName)
            }
        }
    }

    private fun propose(memberId: Long) {
        val now = now()
        val day = now.toKstDate().plusDays(1)
        val dedupKey = "WAKE_UP:$day"
        if (!notificationService.canSendWakeUpProposal(memberId, dedupKey, now)) return
        // AI에 쓸 수 있는 일정이 없는 회원이면 null이다.
        val event =
            calendarService
                .findEvents(memberId, day.atStartOfDay(KST).toInstant(), day.plusDays(1).atStartOfDay(KST).toInstant())
                ?.firstOrNull(::needsWakeUp) ?: return
        val wakeAt = wakeUpTime(event.startAt) ?: return
        val language = memberService.findLanguage(memberId)
        // 푸시를 기다리는 동안 DB 커넥션을 잡지 않는다.
        transactionTemplate.saveThenPush(notificationService) {
            actionRepository.lockByMemberId(memberId)
            val asks = findAlarm(memberId, event.startAt) == null && notificationService.canSendWakeUpProposal(memberId, dedupKey, now)
            val push = if (asks) save(memberId, event, wakeAt, language, dedupKey, now) else null
            Unit to listOfNotNull(push)
        }
    }

    private fun save(
        memberId: Long,
        event: CalendarEventResDto,
        wakeAt: Instant,
        language: MemberLanguage,
        dedupKey: String,
        now: Instant,
    ): PushMessage? {
        val proposal = proposalRepository.save(WakeUpProposal(memberId, event.id, event.title, event.startAt, wakeAt, now))
        return notificationService.saveWakeUpProposal(
            memberId = memberId,
            dedupKey = dedupKey,
            title = defaultNotificationTitle(language),
            body = wakeUpMessage(event.title, event.startAt, wakeAt, now, language),
            deepLink = "/wake-up-proposals/${proposal.id}",
            now = now,
        )
    }

    fun find(
        memberId: Long,
        proposalId: Long,
    ): WakeUpProposalResDto = toResDto(findOwn(memberId, proposalId))

    /**
     * 알람을 폰에 맡긴다. 다시 눌러도 이미 맡긴 알람의 결과를 준다. 폰이 맞추지 못했으면 다시 수락할 수 있다.
     * 명령 하나뿐이고 시각을 여기서 확인해, 실행이 안에서 예외로 멈춰 이 트랜잭션까지 되돌리는 일이 없다.
     */
    fun accept(
        memberId: Long,
        proposalId: Long,
        time: LocalTime?,
        capabilities: Set<DeviceCapability>?,
    ): ActionResult =
        locked(memberId) {
            val proposal = findOwn(memberId, proposalId)
            val alarm = findAccepted(proposal)
            when {
                alarm != null -> aiActionService.findDeviceResult(memberId, requireNotNull(alarm.id))
                !isOpen(proposal) -> closed(ActionKind.SET_ALARM)
                else -> {
                    val command = toCommand(proposal, time)
                    proposal.quietAt = now()
                    aiActionService.execute(memberId, "wake-up:${UUID.randomUUID()}", listOf(command), capabilities).single()
                }
            }
        }

    fun decline(
        memberId: Long,
        proposalId: Long,
    ): WakeUpProposalResDto =
        locked(memberId) {
            val proposal = findOwn(memberId, proposalId)
            if (isOpen(proposal)) close(proposal)
            toResDto(proposal)
        }

    /** 채팅에서 이 제안에 답할 수 있으면 물어본 글. AI가 "응"을 알아듣는 데 쓴다. 다른 결과의 글처럼 한국어다. */
    fun findAsk(
        memberId: Long,
        proposalId: Long,
    ): String? = proposalRepository.findByIdAndMemberId(proposalId, memberId)?.takeIf(::isOpen)?.let { message(it, MemberLanguage.KO) }

    /**
     * 채팅에서 제안을 보고 한 말의 명령을 실행한다. CONFIRM과 CANCEL은 이 제안에 한 답이라 앞서 물어본 다른 일에 쓰지 않는다.
     * 다른 시각의 알람을 말했으면 그것만 맞춘다.
     */
    fun answer(
        memberId: Long,
        proposalId: Long,
        requestKey: String,
        commands: List<ActionCommand>,
        capabilities: Set<DeviceCapability>?,
    ): List<ActionResult> {
        val kinds = commands.map { it.kind }.toSet()
        val others = commands.filterNot { it.kind == ActionKind.CONFIRM.name || it.kind == ActionKind.CANCEL.name }
        val setsAlarm = ActionKind.SET_ALARM.name in kinds
        val declines = !setsAlarm && ActionKind.CANCEL.name in kinds
        val accepts = !setsAlarm && !declines && ActionKind.CONFIRM.name in kinds
        val proposal =
            locked(memberId) {
                proposalRepository.findByIdAndMemberId(proposalId, memberId)?.takeIf(::isOpen)?.also {
                    if (declines) close(it)
                    if (setsAlarm || accepts) it.quietAt = now()
                }
            }
        val told =
            when {
                declines && proposal != null -> ActionResult(ActionKind.CANCEL.name, ActionStatus.DONE, "깨우지 않기로 했어요.")
                declines -> closed(ActionKind.CANCEL)
                accepts && proposal == null -> closed(ActionKind.CONFIRM)
                else -> null
            }
        val toRun = if (accepts && proposal != null) listOf(toCommand(proposal, time = null)) + others else others
        val results = if (toRun.isEmpty()) emptyList() else aiActionService.execute(memberId, requestKey, toRun, capabilities)
        return listOfNotNull(told) + results
    }

    /** 이번 통화에서 꺼낼 제안. 제안마다 한 번만 준다. */
    fun takeForCall(memberId: Long): CallWakeUpProposal? =
        locked(memberId) {
            proposalRepository.findFirstByMemberIdOrderByIdDesc(memberId)?.takeIf { it.quietAt == null && isOpen(it) }?.let {
                it.quietAt = now()
                CallWakeUpProposal(
                    title = it.eventTitle,
                    eventAt = it.eventStartAt.atZone(KST).toOffsetDateTime(),
                    wakeAt = it.wakeAt.atZone(KST).toOffsetDateTime(),
                )
            }
        }

    private fun close(proposal: WakeUpProposal) {
        proposal.declinedAt = now()
        proposal.quietAt = proposal.declinedAt
    }

    private fun toResDto(proposal: WakeUpProposal): WakeUpProposalResDto {
        val alarm = findAccepted(proposal)
        return WakeUpProposalResDto(
            id = requireNotNull(proposal.id),
            status =
                when {
                    proposal.declinedAt != null -> ProposalStatus.DECLINED
                    alarm != null -> ProposalStatus.ACCEPTED
                    isOpen(proposal) -> ProposalStatus.OPEN
                    else -> ProposalStatus.EXPIRED
                },
            text = message(proposal, memberService.findLanguage(proposal.memberId)),
            eventTitle = proposal.eventTitle,
            eventStartAt = proposal.eventStartAt,
            wakeAt = proposal.wakeAt,
            action = alarm?.let { aiActionService.findDeviceResult(proposal.memberId, requireNotNull(it.id)) },
        )
    }

    /** 지금 답할 수 있는지. 물은 뒤에 일정이 바뀌었거나 설정, 연동, 동의를 껐으면 쓰지 못한다. */
    private fun isOpen(proposal: WakeUpProposal): Boolean {
        val memberId = proposal.memberId
        return proposal.declinedAt == null &&
            proposal.wakeAt > now() &&
            aiActionService.isDeviceEnabled() &&
            notificationService.getSetting(memberId).wakeUpProposalEnabled &&
            calendarService.findEvent(memberId, proposal.eventId)?.let {
                calendarService.canUseForAi(memberId, it.source) &&
                    needsWakeUp(it) &&
                    it.title == proposal.eventTitle &&
                    it.startAt == proposal.eventStartAt
            } == true &&
            findAlarm(memberId, proposal.eventStartAt) == null
    }

    private fun findAccepted(proposal: WakeUpProposal): AiAction? =
        if (proposal.declinedAt == null) findAlarm(proposal.memberId, proposal.eventStartAt) else null

    /** 시각이 있고 아직 완료하지 않은 일정인지. 예전 앱은 종일 일정을 표시 없이 0시 시작으로 보낸다. */
    private fun needsWakeUp(event: CalendarEventResDto): Boolean =
        event.completedAt == null && !event.allDay && event.startAt.toKstTime() != LocalTime.MIDNIGHT

    /**
     * 그날 0시부터 [startAt] 앞에 울리도록 말로 맞췄거나 폰이 맞추고 있는 알람.
     * ponytail: 실행 기록만 본다. 24시간이 지났거나 폰에서 직접 맞춘 알람은 모른다. 필요하면 앱이 알람 목록을 알려 줘야 한다.
     */
    private fun findAlarm(
        memberId: Long,
        startAt: Instant,
    ): AiAction? {
        val from = startAt.toKstDate().atStartOfDay(KST).toInstant()
        return listOf(AiActionState.DONE, AiActionState.WAITING)
            .flatMap { actionRepository.findAllByMemberIdAndStateOrderById(memberId, it) }
            .filter { it.kind == ActionKind.SET_ALARM }
            .lastOrNull { action ->
                val command = action.detail?.device?.command
                val at = command?.at
                at != null &&
                    at >= from &&
                    at < startAt &&
                    (action.state == AiActionState.DONE || command.expiresAt?.isAfter(now()) == true)
            }
    }

    /** 말로 "7시에 깨워줘"라고 한 것과 같은 명령. */
    private fun toCommand(
        proposal: WakeUpProposal,
        time: LocalTime?,
    ): ActionCommand {
        val date = proposal.eventStartAt.toKstDate()
        val at = time?.truncatedTo(ChronoUnit.MINUTES) ?: proposal.wakeAt.toKstTime()
        val wakeAt = date.atTime(at).atZone(KST).toInstant()
        if (wakeAt <= now() || wakeAt >= proposal.eventStartAt) {
            throw ExpectedException("깨울 시각은 지금보다 뒤이고 일정보다 앞이어야 합니다.", HttpStatus.BAD_REQUEST)
        }
        return ActionCommand(ActionKind.SET_ALARM.name, title = proposal.eventTitle, date = date.toString(), time = at.toString())
    }

    private fun message(
        proposal: WakeUpProposal,
        language: MemberLanguage,
    ): String = wakeUpMessage(proposal.eventTitle, proposal.eventStartAt, proposal.wakeAt, now(), language)

    private fun closed(kind: ActionKind) = ActionResult(kind.name, ActionStatus.NOT_ALLOWED, CLOSED)

    private fun findOwn(
        memberId: Long,
        proposalId: Long,
    ): WakeUpProposal =
        proposalRepository.findByIdAndMemberId(proposalId, memberId)
            ?: throw ExpectedException("제안을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)

    /** 버튼을 두 번 눌러도 알람이 하나만 생기게 말로 시킨 일과 같은 잠금으로 줄 세운다. */
    private fun <T> locked(
        memberId: Long,
        block: () -> T,
    ): T =
        transactionTemplate.execute {
            actionRepository.lockByMemberId(memberId)
            block()
        } as T

    private fun now(): Instant = clock.nowMillis()
}
