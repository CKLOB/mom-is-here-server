package com.cklob.momishere.domain.ai

import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class AiStyleServiceImpl(
    private val aiStyleSettingRepository: AiStyleSettingRepository,
) : AiStyleService {
    override fun get(reqDto: GetAiStyleReqDto): AiStyleResDto = styleOf(reqDto.memberId).toResDto()

    @Transactional
    override fun update(reqDto: UpdateAiStyleReqDto): AiStyleResDto {
        // 설정 행이 없는 회원이 연달아 저장해도 유일 제약에 걸리지 않도록 upsert 한 문장으로 저장한다.
        aiStyleSettingRepository.saveStyle(reqDto.memberId, reqDto.style.name)
        return reqDto.style.toResDto()
    }

    override fun getPromptInstruction(reqDto: GetAiStyleReqDto): String = promptInstruction(styleOf(reqDto.memberId))

    private fun styleOf(memberId: Long): AiStyle = aiStyleSettingRepository.findByIdOrNull(memberId)?.style ?: AiStyle.DEFAULT
}
