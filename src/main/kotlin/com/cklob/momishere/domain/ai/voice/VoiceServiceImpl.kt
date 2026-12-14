package com.cklob.momishere.domain.ai.voice

import org.springframework.stereotype.Service

@Service
class VoiceServiceImpl(
    private val aiSpeechClient: AiSpeechClient,
) : VoiceService {
    override fun transcribe(
        memberId: Long,
        reqDto: TranscribeVoiceReqDto,
    ): TranscriptResDto = TranscriptResDto(aiSpeechClient.transcribe(memberId, reqDto.audio))

    override fun synthesize(
        memberId: Long,
        reqDto: SynthesizeSpeechReqDto,
    ): ByteArray = aiSpeechClient.synthesize(memberId, reqDto.text.trim())
}
