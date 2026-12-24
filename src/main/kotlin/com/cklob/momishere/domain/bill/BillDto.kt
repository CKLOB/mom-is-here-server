package com.cklob.momishere.domain.bill

import com.fasterxml.jackson.annotation.JsonIgnore
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.LocalDate

data class SaveBillReqDto(
    @field:NotBlank(message = "name은 필수입니다.")
    @field:Size(max = 50, message = "name은 50자 이하여야 합니다.")
    val name: String,
    @Schema(description = "금액(원)입니다. 매달 달라지면 비워 둡니다.")
    @field:Min(0, message = "amount는 0 이상이어야 합니다.")
    val amount: Long? = null,
    @Schema(description = "매달 내는 날(1~31)입니다. 그 날이 없는 달은 마지막 날입니다.")
    @field:NotNull(message = "dayOfMonth는 필수입니다.")
    @field:Min(1, message = "dayOfMonth는 1 이상이어야 합니다.")
    @field:Max(31, message = "dayOfMonth는 31 이하여야 합니다.")
    val dayOfMonth: Int?,
    @Schema(description = "며칠 전에 한 번 더 알릴지입니다. 0이면 당일에만 알립니다.")
    @field:Min(0, message = "remindDaysBefore는 0 이상이어야 합니다.")
    @field:Max(14, message = "remindDaysBefore는 14 이하여야 합니다.")
    val remindDaysBefore: Int = 3,
)

data class PayBillReqDto(
    @Schema(description = "낸 납부일입니다. 조회 응답의 nextDueOn을 그대로 보냅니다. 같은 값을 다시 보내도 결과가 같습니다.")
    @field:NotNull(message = "dueOn은 필수입니다.")
    val dueOn: LocalDate?,
)

data class BillResDto(
    val id: Long,
    val name: String,
    val amount: Long?,
    val dayOfMonth: Int,
    val remindDaysBefore: Int,
    @Schema(description = "아직 내지 않은 가장 가까운 납부일입니다.")
    val nextDueOn: LocalDate,
    /** 이 납부일까지는 냈다. 말로 시킨 일을 되돌릴 때 쓴다. */
    @get:JsonIgnore
    val paidThrough: LocalDate? = null,
)

fun Bill.toResDto(today: LocalDate) =
    BillResDto(
        id = requireNotNull(id),
        name = name,
        amount = amount,
        dayOfMonth = dayOfMonth,
        remindDaysBefore = remindDaysBefore,
        nextDueOn = nextDueOn(dayOfMonth, today, paidThrough),
        paidThrough = paidThrough,
    )
