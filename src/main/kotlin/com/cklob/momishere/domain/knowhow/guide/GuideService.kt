package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.routine.RoutineResDto

interface GuideService {
    /** 생활 질문이나 예정 작업에 맞춰 근거 문서로 준비물과 단계를 만들고 저장한다. */
    fun createGuide(
        memberId: Long,
        reqDto: CreateGuideReqDto,
    ): GuideResDto

    fun getGuide(
        memberId: Long,
        guideId: Long,
    ): GuideResDto

    fun setItemChecked(
        memberId: Long,
        guideId: Long,
        itemId: Long,
        checked: Boolean,
    ): GuideResDto

    /** 가이드 제목으로 반복 작업을 만들고 가이드에 연결한다. */
    fun createRoutine(
        memberId: Long,
        guideId: Long,
        reqDto: CreateRoutineFromGuideReqDto,
    ): RoutineResDto
}
