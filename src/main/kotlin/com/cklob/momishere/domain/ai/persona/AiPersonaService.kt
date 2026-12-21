package com.cklob.momishere.domain.ai.persona

interface AiPersonaService {
    fun create(reqDto: CreateAiPersonaReqDto): AiPersonaResDto

    fun list(memberId: Long): List<AiPersonaResDto>

    fun get(reqDto: AiPersonaIdReqDto): AiPersonaResDto

    fun update(reqDto: UpdateAiPersonaReqDto): AiPersonaResDto

    fun delete(reqDto: AiPersonaIdReqDto)

    fun uploadPhoto(reqDto: UploadAiPersonaPhotoReqDto): AiPersonaResDto

    fun getPhoto(reqDto: AiPersonaIdReqDto): AiPersonaPhotoContent

    fun deletePhoto(reqDto: AiPersonaIdReqDto)

    /** 채팅·통화 연동용. 본인 페르소나가 아니거나 없으면 404를 던진다. */
    fun findOwnedForPrompt(reqDto: AiPersonaIdReqDto): AiPersonaPromptData
}
