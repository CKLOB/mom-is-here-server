package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.domain.ai.call.CallPersona
import com.cklob.momishere.domain.ai.call.callPersonaFor
import com.cklob.momishere.domain.auth.MemberService
import org.springframework.stereotype.Service

@Service
class VoiceServiceImpl(
    private val aiSpeechClient: AiSpeechClient,
    private val memberService: MemberService,
    private val defaultVoices: DefaultVoiceProperties,
) : VoiceService {
    override fun transcribe(
        memberId: Long,
        reqDto: TranscribeVoiceReqDto,
    ): TranscriptResDto = TranscriptResDto(aiSpeechClient.transcribe(memberId, reqDto.audio, memberService.findLanguage(memberId)))

    override fun synthesize(
        memberId: Long,
        reqDto: SynthesizeSpeechReqDto,
    ): ByteArray = aiSpeechClient.synthesize(memberId, reqDto.text.trim(), language = memberService.findLanguage(memberId))

    override fun listDefaultVoices(relationLabel: String?): List<DefaultVoiceResDto> {
        val persona = relationLabel?.let { callPersonaFor(it, CallPersona.MOM) }
        return defaultVoices.options.filter { persona == null || it.persona == persona }.map { it.toResDto() }
    }
}
