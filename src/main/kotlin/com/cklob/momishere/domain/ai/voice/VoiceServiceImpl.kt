package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.domain.ai.call.CallPersona
import com.cklob.momishere.domain.ai.call.callPersonaFor
import com.cklob.momishere.domain.ai.call.relationGroupFor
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

    /**
     * 관계에 맞는 목소리를 먼저 주고, 그 관계로 나눠 둔 목소리가 없으면 지금처럼 엄마·아빠로만 가른다.
     * 엄마를 고른 사람에게 할머니로만 나눠 둔 목소리가 섞이지 않게, 폴백은 관계로 나누지 않은(`relation`이
     * `null`인) 목소리만 본다.
     */
    override fun listDefaultVoices(relationLabel: String?): List<DefaultVoiceResDto> {
        if (relationLabel == null) return defaultVoices.options.map { it.toResDto() }
        val group = relationGroupFor(relationLabel, CallPersona.MOM)
        val matched = defaultVoices.options.filter { it.relation == group }
        if (matched.isNotEmpty()) return matched.map { it.toResDto() }
        val persona = callPersonaFor(relationLabel, CallPersona.MOM)
        return defaultVoices.options.filter { it.persona == persona && it.relation == null }.map { it.toResDto() }
    }
}
