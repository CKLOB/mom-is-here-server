package com.cklob.momishere.domain.dailycare

interface DailyCareService {
    /** 아침 알림: 날씨, 오늘 일정, 할 일, 공과금. 하루 한 번이고 알릴 것이 없으면 보내지 않는다. 보낸 수를 돌려준다. */
    fun sendMorning(): Int

    /** 유통기한이 오늘이나 내일까지인 재료와, 그 재료가 들어가는 가족 레시피를 알린다. */
    fun sendExpiry(): Int

    /** 월요일부터 지금까지 한 집안일을 돌아본다. 한 일이 없으면 보내지 않는다. */
    fun sendWeekly(): Int

    /** 연결된 부모에게 "오늘 잘 지낸다"고만 전한다. 하루 한 번이고, 다른 생활 정보는 담지 않는다. */
    fun sendWellbeing(memberId: Long): WellbeingResDto
}

data class WellbeingResDto(
    /** 이번 요청으로 전했으면 true, 오늘 이미 전했으면 false. */
    val sent: Boolean,
)
