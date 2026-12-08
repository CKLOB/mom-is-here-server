package com.cklob.momishere.domain.ai

import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class AiStyleServiceImpl(
    private val aiStyleSettingRepository: AiStyleSettingRepository,
) : AiStyleService {
    override fun get(reqDto: GetAiStyleReqDto): AiStyleResDto = styleOf(reqDto.userId).toResDto()

    @Transactional
    override fun update(reqDto: UpdateAiStyleReqDto): AiStyleResDto {
        val setting = aiStyleSettingRepository.findByIdOrNull(reqDto.userId)
        if (setting == null) {
            aiStyleSettingRepository.save(AiStyleSetting(userId = reqDto.userId, style = reqDto.style))
        } else {
            setting.style = reqDto.style
        }
        return reqDto.style.toResDto()
    }

    override fun getPromptInstruction(reqDto: GetAiStyleReqDto): String = promptInstruction(styleOf(reqDto.userId))

    private fun styleOf(userId: Long): AiStyle = aiStyleSettingRepository.findByIdOrNull(userId)?.style ?: AiStyle.DEFAULT
}
