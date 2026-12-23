package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.routine.RoutineResDto
import org.springframework.data.domain.Page

interface GuideService {
    /** 생활 질문이나 예정 작업에 맞춰 근거 문서로 준비물과 단계를 만들고 저장한다. */
    fun createGuide(
        memberId: Long,
        reqDto: CreateGuideReqDto,
    ): GuideResDto

    /** 본인의 가이드를 최신순으로 돌려준다. */
    fun queryGuides(
        memberId: Long,
        reqDto: QueryGuideReqDto,
    ): Page<GuideSummaryResDto>

    /** 가이드에서 만든 작업은 남긴다. */
    fun deleteGuide(
        memberId: Long,
        guideId: Long,
    )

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
