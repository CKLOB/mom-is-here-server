package com.cklob.momishere.domain.ai.voice

/** 음성 질문 전사와 답변 음성 합성. 음성과 전사 결과를 저장하지 않는다. AI 대화와 묶지 않고 따로 부를 수 있다(#20에서 묶는다). */
interface VoiceService {
    fun transcribe(
        memberId: Long,
        reqDto: TranscribeVoiceReqDto,
    ): TranscriptResDto

    /** mp3 바이트를 돌려준다. */
    fun synthesize(
        memberId: Long,
        reqDto: SynthesizeSpeechReqDto,
    ): ByteArray

    /** 통화에서 고를 수 있는 기본 목소리. 관계 호칭을 주면 그 관계에 어울리는 것만 돌려준다. */
    fun listDefaultVoices(relationLabel: String?): List<DefaultVoiceResDto>
}
