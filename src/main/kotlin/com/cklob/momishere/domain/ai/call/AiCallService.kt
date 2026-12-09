package com.cklob.momishere.domain.ai.call

import com.cklob.momishere.domain.routine.RoutineResDto

/** AI 엄빠 실시간 통화. 음성은 앱과 OpenAI Realtime API가 직접 주고받고, 서버는 세션과 지표만 다룬다. */
interface AiCallService {
    /** 사용자 말투 설정을 넣은 세션 설정으로 임시 키를 만들고 통화 기록을 연다. */
    fun start(reqDto: StartAiCallReqDto): AiCallStartResDto

    /** 응답 지연 지표를 기록하고 통화를 닫는다. 이미 닫힌 통화면 기록을 바꾸지 않는다. */
    fun end(reqDto: EndAiCallReqDto): AiCallResDto

    /** 통화 중 AI가 제안하고 사용자가 앱에서 확인한 작업을 루틴으로 저장한다. */
    fun registerTask(reqDto: RegisterCallTaskReqDto): RoutineResDto

    /** 최대 통화 시간이 지났는데 열려 있는 통화를 자동 종료로 닫고, 닫은 수를 돌려준다. */
    fun endStaleCalls(): Int
}
