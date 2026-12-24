package com.cklob.momishere.domain.bill

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate

@Service
@Transactional(readOnly = true)
class BillServiceImpl(
    private val billRepository: BillRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : BillService {
    override fun list(memberId: Long): List<BillResDto> =
        billRepository.findAllByMemberIdOrderByIdAsc(memberId).map { it.toResDto(today()) }.sortedBy { it.nextDueOn }

    @Transactional
    override fun create(
        memberId: Long,
        reqDto: SaveBillReqDto,
    ): BillResDto =
        billRepository
            .save(
                Bill(
                    memberId = memberId,
                    name = reqDto.name.trim(),
                    amount = reqDto.amount,
                    dayOfMonth = requireNotNull(reqDto.dayOfMonth),
                    remindDaysBefore = reqDto.remindDaysBefore,
                ),
            ).toResDto(today())

    @Transactional
    override fun update(
        memberId: Long,
        billId: Long,
        reqDto: SaveBillReqDto,
    ): BillResDto {
        val bill = find(memberId, billId)
        bill.change(reqDto)
        return billRepository.save(bill).toResDto(today())
    }

    @Transactional
    override fun markPaid(
        memberId: Long,
        billId: Long,
        reqDto: PayBillReqDto,
    ): BillResDto {
        val bill = find(memberId, billId)
        val dueOn = requireNotNull(reqDto.dueOn)
        val paidThrough = bill.paidThrough
        if (paidThrough == null || dueOn.isAfter(paidThrough)) {
            // 먼 날짜를 받으면 그때까지 알림이 끊긴다
            if (dueOn.isAfter(nextDueOn(bill.dayOfMonth, today(), paidThrough))) {
                throw ExpectedException("아직 오지 않은 다음 납부일은 냈다고 표시할 수 없습니다.", HttpStatus.BAD_REQUEST)
            }
            bill.paidThrough = dueOn
        }
        return billRepository.save(bill).toResDto(today())
    }

    @Transactional
    override fun delete(
        memberId: Long,
        billId: Long,
    ) = billRepository.delete(find(memberId, billId))

    @Transactional
    override fun restore(
        memberId: Long,
        billId: Long,
        before: SaveBillReqDto,
        paidThrough: LocalDate?,
    ): BillResDto {
        val bill =
            billRepository.findByIdAndMemberId(billId, memberId)
                ?: Bill(memberId = memberId, name = before.name, dayOfMonth = requireNotNull(before.dayOfMonth))
        bill.change(before)
        bill.paidThrough = paidThrough
        return billRepository.save(bill).toResDto(today())
    }

    private fun Bill.change(reqDto: SaveBillReqDto) {
        name = reqDto.name.trim()
        amount = reqDto.amount
        dayOfMonth = requireNotNull(reqDto.dayOfMonth)
        remindDaysBefore = reqDto.remindDaysBefore
    }

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun find(
        memberId: Long,
        billId: Long,
    ): Bill =
        billRepository.findByIdAndMemberId(billId, memberId)
            ?: throw ExpectedException("존재하지 않는 공과금입니다.", HttpStatus.NOT_FOUND)
}
