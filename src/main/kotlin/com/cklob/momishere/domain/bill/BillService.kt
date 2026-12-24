package com.cklob.momishere.domain.bill

import java.time.LocalDate

interface BillService {
    fun list(memberId: Long): List<BillResDto>

    fun create(
        memberId: Long,
        reqDto: SaveBillReqDto,
    ): BillResDto

    fun update(
        memberId: Long,
        billId: Long,
        reqDto: SaveBillReqDto,
    ): BillResDto

    /** 냈다고 표시하면 다음 달 납부일까지 알리지 않는다. */
    fun markPaid(
        memberId: Long,
        billId: Long,
        reqDto: PayBillReqDto,
    ): BillResDto

    fun delete(
        memberId: Long,
        billId: Long,
    )

    /** 말로 바꾼 값과 낸 기록을 되돌린다. 지웠으면 새 ID로 다시 만든다. */
    fun restore(
        memberId: Long,
        billId: Long,
        before: SaveBillReqDto,
        paidThrough: LocalDate?,
    ): BillResDto
}
