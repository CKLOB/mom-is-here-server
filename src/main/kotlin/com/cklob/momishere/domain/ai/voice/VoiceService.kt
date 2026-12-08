package com.cklob.momishere.domain.ai.voice

/** 음성 질문 전사와 답변 음성 합성. AI 대화와 묶지 않고 따로 부를 수 있다(#20에서 묶는다). */
interface VoiceService {
    fun transcribe(reqDto: TranscribeVoiceReqDto): VoiceTranscriptResDto

    /** mp3 바이트를 돌려준다. */
    fun synthesize(reqDto: SynthesizeSpeechReqDto): ByteArray

    fun queryTranscripts(reqDto: QueryVoiceTranscriptsReqDto): List<VoiceTranscriptResDto>

    fun deleteTranscript(reqDto: DeleteVoiceTranscriptReqDto)

    fun deleteAllTranscripts(reqDto: DeleteAllVoiceTranscriptsReqDto)
}
