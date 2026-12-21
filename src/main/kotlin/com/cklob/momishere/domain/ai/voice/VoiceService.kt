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
}
