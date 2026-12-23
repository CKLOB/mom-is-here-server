package com.cklob.momishere.domain.bill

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
}
