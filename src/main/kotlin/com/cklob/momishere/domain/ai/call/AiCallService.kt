package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.routine.RoutineResDto
import com.cklob.momishere.global.ai.CallVoice

/** AI 엄빠 실시간 통화. 음성은 앱과 AI 서비스 `/v1/calls` WebSocket이 직접 주고받고, 서버는 통화 맥락·티켓·지표만 다룬다. */
interface AiCallService {
    /** 통화 맥락(말투·승인한 부모 프로필·가족 범위)을 만들고 통화 기록을 연 뒤, 앱이 AI 서비스에 붙을 티켓을 발급한다. */
    fun start(reqDto: StartAiCallReqDto): AiCallStartResDto

    /**
     * 통화가 고르는 순서로 고른 목소리. 등록한 음색, 페르소나에 고른 기본 목소리 순서이고 둘 다 없으면 null이다.
     * 등록한 음색이면 통화를 시작할 때처럼 확인하고 합성 횟수에 센다.
     */
    fun findVoice(
        memberId: Long,
        voiceOwnerId: Long?,
        personaId: Long?,
    ): CallVoice?

    /** 앱이 AI 서비스 메시지에서 모은 응답 지연·발화 중단 수를 기록하고 통화를 닫는다. 이미 닫힌 통화면 기록을 바꾸지 않는다. */
    fun end(reqDto: EndAiCallReqDto): AiCallResDto

    /** 통화 중 AI가 제안하고 사용자가 앱에서 확인한 작업을 루틴으로 저장한다. */
    fun registerTask(reqDto: RegisterCallTaskReqDto): RoutineResDto

    /** 진행 중인 통화를 건 회원. 없거나 끝났거나 최대 통화 시간이 지난 통화면 404를 던진다. */
    fun findOngoingMemberId(callId: Long): Long

    /** [findOngoingMemberId]에 통화를 시작한 앱이 할 수 있는 일을 더한 것. */
    fun findOngoingCall(callId: Long): OngoingCallDto

    /** 최대 통화 시간이 지났는데 열려 있는 통화를 자동 종료로 닫고, 닫은 수를 돌려준다. */
    fun endStaleCalls(): Int
}
