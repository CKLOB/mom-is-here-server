package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.domain.auth.MemberService
import org.springframework.stereotype.Service

@Service
class VoiceServiceImpl(
    private val aiSpeechClient: AiSpeechClient,
    private val memberService: MemberService,
) : VoiceService {
    override fun transcribe(
        memberId: Long,
        reqDto: TranscribeVoiceReqDto,
    ): TranscriptResDto = TranscriptResDto(aiSpeechClient.transcribe(memberId, reqDto.audio, memberService.findLanguage(memberId)))

    override fun synthesize(
        memberId: Long,
        reqDto: SynthesizeSpeechReqDto,
    ): ByteArray = aiSpeechClient.synthesize(memberId, reqDto.text.trim(), language = memberService.findLanguage(memberId))
}
