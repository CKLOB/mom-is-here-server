package com.cklob.momishere.domain.ai.voice

import org.springframework.stereotype.Service

@Service
class VoiceServiceImpl(
    private val openAiSpeechClient: OpenAiSpeechClient,
) : VoiceService {
    override fun transcribe(reqDto: TranscribeVoiceReqDto): TranscriptResDto = TranscriptResDto(openAiSpeechClient.transcribe(reqDto.audio))

    override fun synthesize(reqDto: SynthesizeSpeechReqDto): ByteArray = openAiSpeechClient.synthesize(reqDto.text.trim())
}
