package com.cklob.momishere.domain.ai.voiceclone

/** 동의 기반 음성 클로닝(AI-05). 등록·조회·삭제와 연결된 사람의 음색으로 하는 생활 안내 합성. */
interface VoiceCloneService {
    fun register(reqDto: RegisterVoiceCloneReqDto): VoiceCloneResDto

    fun get(memberId: Long): VoiceCloneResDto

    /** 등록한 음색을 공급자와 DB에서 지운다. 없으면 아무것도 하지 않는다. */
    fun delete(memberId: Long)

    /** 음색이 없거나 동의가 철회됐으면 기본 음성으로 합성한다. */
    fun synthesize(reqDto: SynthesizeClonedSpeechReqDto): SynthesizedSpeechResDto
}
