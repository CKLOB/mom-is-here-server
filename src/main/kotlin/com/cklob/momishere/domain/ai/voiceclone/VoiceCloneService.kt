package com.cklob.momishere.domain.ai.voiceclone

/** 동의 기반 음성 클로닝(AI-05). 등록·조회·삭제와 연결된 사람의 음색으로 하는 생활 안내 합성. */
interface VoiceCloneService {
    fun register(reqDto: RegisterVoiceCloneReqDto): VoiceCloneResDto

    fun get(memberId: Long): VoiceCloneResDto

    /** 등록한 음색을 공급자와 DB에서 지운다. 없으면 아무것도 하지 않는다. 공급자 삭제가 실패하면 DB 행을 남기고 던진다. 다시 부르면 된다. */
    fun delete(memberId: Long)

    /**
     * 통화에 쓸 등록 음색의 공급자 ID. 음색이 없거나 소유자가 동의를 철회했으면 null이라 페르소나 기본 음성으로 말한다.
     * 본인이나 연결된 사람만 쓸 수 있고, 쓸 때마다 합성 횟수 한도에 센다.
     */
    fun findCallVoiceId(
        requesterId: Long,
        ownerId: Long,
    ): String?

    /** 음색이 없거나 동의가 철회됐으면 기본 음성으로 합성한다. */
    fun synthesize(reqDto: SynthesizeClonedSpeechReqDto): SynthesizedSpeechResDto
}
