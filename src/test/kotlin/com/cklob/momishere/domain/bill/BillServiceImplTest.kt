package com.cklob.momishere.domain.bill

import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.http.HttpStatus
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BillServiceImplTest {
    private val repository = mock(BillRepository::class.java)
    private val clock = Clock.fixed(Instant.parse("2027-02-10T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val service = BillServiceImpl(repository, clock)

    private fun day(value: String) = LocalDate.parse(value)

    @Test
    fun `납부일은 짧은 달이면 말일이고, 지났거나 냈으면 다음 달로 넘어간다`() {
        assertEquals(day("2027-02-28"), nextDueOn(31, day("2027-02-10"), null))
        assertEquals(day("2027-02-10"), nextDueOn(10, day("2027-02-10"), null))
        assertEquals(day("2027-03-09"), nextDueOn(9, day("2027-02-10"), null))
        assertEquals(day("2027-03-31"), nextDueOn(31, day("2027-02-10"), day("2027-02-28")))
        assertEquals(day("2028-01-05"), nextDueOn(5, day("2027-12-20"), null))
    }

    @Test
    fun `정한 날수 전과 당일에만 알린다`() {
        val bill = BillResDto(1L, "월세", null, 25, 3, day("2027-02-25"))

        assertEquals(
            listOf("2027-02-22", "2027-02-25"),
            (20..25).map { day("2027-02-$it") }.filter { isBillReminderDay(bill, it) }.map { it.toString() },
        )
    }

    @Test
    fun `냈다고 두 번 눌러도 한 달만 넘어가고, 먼 납부일은 거절한다`() {
        val bill = Bill(memberId = 1L, name = "월세", dayOfMonth = 25, id = 7L)
        given(repository.findByIdAndMemberId(7L, 1L)).willReturn(bill)
        given(repository.save(any(Bill::class.java))).willReturn(bill)

        repeat(2) {
            assertEquals(day("2027-03-25"), service.markPaid(1L, 7L, PayBillReqDto(day("2027-02-25"))).nextDueOn)
        }
        val e = assertFailsWith<ExpectedException> { service.markPaid(1L, 7L, PayBillReqDto(day("2030-01-25"))) }
        assertEquals(HttpStatus.BAD_REQUEST, e.status)
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.delete(2L, 7L) }.status)
    }

    @Test
    fun `되돌리면 있던 것은 그대로 고치고 지운 것은 낸 기록까지 다시 만든다`() {
        val bill = Bill(memberId = 1L, name = "집세", amount = 1, dayOfMonth = 1, paidThrough = day("2027-02-25"), id = 7L)
        val saved = mutableListOf<Bill>()
        given(repository.findByIdAndMemberId(7L, 1L)).willReturn(bill)
        given(repository.save(any(Bill::class.java))).willAnswer { call ->
            val it = call.getArgument<Bill>(0)
            saved += it
            Bill(it.memberId, it.name, it.amount, it.dayOfMonth, it.remindDaysBefore, it.paidThrough, id = it.id ?: 8L)
        }
        val before = SaveBillReqDto("월세", 500_000, 25, 5)

        assertEquals(BillResDto(7L, "월세", 500_000, 25, 5, day("2027-02-25"), null), service.restore(1L, 7L, before, null))
        // 다른 회원의 ID로는 그 회원의 것을 고치지 않는다.
        val paid = service.restore(2L, 7L, before, day("2027-02-25"))

        assertEquals(BillResDto(8L, "월세", 500_000, 25, 5, day("2027-03-25"), day("2027-02-25")), paid)
        assertEquals(listOf(1L, 2L), saved.map { it.memberId })
        assertEquals("월세", bill.name)
    }
}
