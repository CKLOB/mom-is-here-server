package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.toKstDate
import com.cklob.momishere.domain.bill.BillService
import com.cklob.momishere.domain.bill.PayBillReqDto
import com.cklob.momishere.domain.bill.SaveBillReqDto
import com.cklob.momishere.domain.bill.dueDateIn
import jakarta.validation.Validator
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

@Component
class BillActions(
    private val billService: BillService,
    private val validator: Validator,
    private val clock: Clock = Clock.systemUTC(),
) : ActionHandler {
    override val type = ActionTargetType.BILL

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val bills = billService.list(memberId).map { it.toTarget() }
        if (command.title != null) return matchByTitle(command.title, bills) { it.name() }
        if (kind != ActionKind.PAY_BILL) return bills
        return bills.filter { payable(requireNotNull(it.bill)) != null }.ifEmpty {
            throw ActionStop(ActionStatus.NOT_FOUND, "아직 내지 않은 고정 지출이 없어요.")
        }
    }

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ) = billService.list(memberId).find { it.id == target.bill?.id }?.toTarget()

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val bill = target?.bill
        return when {
            bill == null -> {
                val name = command.requireTitle()
                command.amount ?: throw ActionStop(ActionStatus.INVALID, "얼마를 내는지 금액을 알려 주세요.")
                command.dayOfMonth ?: throw ActionStop(ActionStatus.INVALID, "매달 며칠에 내는지 알려 주세요.")
                val reqDto = validated(SaveBillReqDto(name, command.amount, command.dayOfMonth))
                ({ ActionStep(after = billService.create(memberId, reqDto).toTarget()) })
            }
            kind == ActionKind.UPDATE_BILL -> {
                if (listOf(command.newTitle, command.amount, command.dayOfMonth).all { it == null }) throw nothingToChange()
                val reqDto =
                    validated(
                        SaveBillReqDto(
                            name = command.newTitle ?: bill.name,
                            amount = command.amount ?: bill.amount,
                            dayOfMonth = command.dayOfMonth ?: bill.dayOfMonth,
                            remindDaysBefore = bill.remindDaysBefore,
                        ),
                    )
                ({ ActionStep(target, billService.update(memberId, bill.id, reqDto).toTarget()) })
            }
            kind == ActionKind.PAY_BILL -> {
                val dueOn =
                    payable(bill) ?: throw ActionStop(
                        ActionStatus.NOT_ALLOWED,
                        "'${bill.name}' ${ActionText(today()).date(nearestDue(bill))} 납부일은 이미 냈다고 표시했어요.",
                    )
                ({ ActionStep(target, billService.markPaid(memberId, bill.id, PayBillReqDto(dueOn)).toTarget()) })
            }
            else -> (
                {
                    billService.delete(memberId, bill.id)
                    ActionStep(before = target)
                }
            )
        }
    }

    private fun validated(reqDto: SaveBillReqDto): SaveBillReqDto {
        if (reqDto.amount?.let { it < 0 } == true) throw ActionStop(ActionStatus.INVALID, "금액은 0원 이상이어야 해요.")
        if (reqDto.dayOfMonth !in 1..31) throw ActionStop(ActionStatus.INVALID, "매달 내는 날은 1일부터 31일까지로 알려 주세요.")
        return validator.requireValid(reqDto)
    }

    /** 냈다고 표시할 납부일. 이미 냈으면 null이다. */
    private fun payable(bill: ActionBill): LocalDate? = nearestDue(bill).takeUnless { bill.isPaid(it) }

    /**
     * "냈어"가 가리키는 납부일. 오늘과 가까운 쪽이되, 이번 달 납부일이 지났고 아직 내지 않았으면 그날이다.
     * 늦게 낸 것을 다음 달 것으로 표시하면 다음 달 알림이 사라진다.
     */
    private fun nearestDue(bill: ActionBill): LocalDate {
        val today = today()
        val month = YearMonth.from(today)
        val dues = (-1L..1L).map { dueDateIn(month.plusMonths(it), bill.dayOfMonth) }
        val past = dues.last { it <= today }
        val next = dues.first { it >= today }
        if (YearMonth.from(past) == month && !bill.isPaid(past)) return past
        return if (ChronoUnit.DAYS.between(past, today) <= ChronoUnit.DAYS.between(today, next)) past else next
    }

    private fun ActionBill.isPaid(dueOn: LocalDate): Boolean = paidThrough?.let { dueOn <= it } == true

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) {
        val before = step.before?.bill ?: return billService.delete(memberId, requireNotNull(step.after?.bill).id)
        val reqDto = SaveBillReqDto(before.name, before.amount, before.dayOfMonth, before.remindDaysBefore)
        billService.restore(memberId, before.id, reqDto, before.paidThrough)
    }

    private fun today(): LocalDate = clock.nowMillis().toKstDate()
}
