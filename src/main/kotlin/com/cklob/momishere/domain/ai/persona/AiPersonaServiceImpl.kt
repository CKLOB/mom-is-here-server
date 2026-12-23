package com.cklob.momishere.domain.ai.persona

import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.context.event.EventListener
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
@Transactional(readOnly = true)
class AiPersonaServiceImpl(
    private val aiPersonaRepository: AiPersonaRepository,
    private val aiPersonaPhotoRepository: AiPersonaPhotoRepository,
) : AiPersonaService {
    @Transactional
    override fun create(reqDto: CreateAiPersonaReqDto): AiPersonaResDto {
        val name = normalizeRequiredText(reqDto.name, "이름", MAX_PERSONA_NAME_LENGTH)
        val relationLabel = normalizeRequiredText(reqDto.relationLabel, "관계 호칭", MAX_PERSONA_RELATION_LABEL_LENGTH)
        val traits = normalizeOptionalTraits(reqDto.traits)
        if (aiPersonaRepository.countByMemberId(reqDto.memberId) >= MAX_PERSONAS_PER_MEMBER) {
            throw ExpectedException("페르소나는 최대 ${MAX_PERSONAS_PER_MEMBER}개까지 만들 수 있습니다.", HttpStatus.CONFLICT)
        }
        val now = Instant.now()
        val saved =
            aiPersonaRepository.save(
                AiPersona(
                    memberId = reqDto.memberId,
                    name = name,
                    relationLabel = relationLabel,
                    traits = traits,
                    tonePreset = reqDto.tonePreset,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        return saved.toResDto()
    }

    override fun list(memberId: Long): List<AiPersonaResDto> =
        aiPersonaRepository.findAllByMemberIdOrderByCreatedAtAscIdAsc(memberId).map { it.toResDto() }

    override fun get(reqDto: AiPersonaIdReqDto): AiPersonaResDto = findOwned(reqDto.personaId, reqDto.memberId).toResDto()

    @Transactional
    override fun update(reqDto: UpdateAiPersonaReqDto): AiPersonaResDto {
        val persona = findOwned(reqDto.personaId, reqDto.memberId)
        val name = reqDto.name?.let { normalizeRequiredText(it, "이름", MAX_PERSONA_NAME_LENGTH) }
        val relationLabel = reqDto.relationLabel?.let { normalizeRequiredText(it, "관계 호칭", MAX_PERSONA_RELATION_LABEL_LENGTH) }
        val traits = reqDto.traits?.let { normalizeOptionalTraits(it) }
        persona.update(
            name = name,
            relationLabel = relationLabel,
            traits = traits,
            traitsProvided = reqDto.traits != null,
            tonePreset = reqDto.tonePreset,
            tonePresetProvided = reqDto.tonePreset != null || reqDto.clearTonePreset,
        )
        return aiPersonaRepository.save(persona).toResDto()
    }

    @Transactional
    override fun delete(reqDto: AiPersonaIdReqDto) {
        val persona = findOwned(reqDto.personaId, reqDto.memberId)
        val personaId = requireNotNull(persona.id)
        if (persona.hasPhoto) {
            aiPersonaPhotoRepository.deleteAllByPersonaIdIn(listOf(personaId))
        }
        aiPersonaRepository.delete(persona)
    }

    @Transactional
    override fun uploadPhoto(reqDto: UploadAiPersonaPhotoReqDto): AiPersonaResDto {
        val contentType = validatePersonaPhoto(reqDto.bytes)
        val persona = findOwned(reqDto.personaId, reqDto.memberId)
        val personaId = requireNotNull(persona.id)
        val now = Instant.now()
        val existing = aiPersonaPhotoRepository.findById(personaId).orElse(null)
        if (existing != null) {
            existing.photoData = reqDto.bytes
            existing.contentType = contentType
            existing.updatedAt = now
            aiPersonaPhotoRepository.save(existing)
        } else {
            aiPersonaPhotoRepository.save(
                AiPersonaPhoto(
                    personaId = personaId,
                    photoData = reqDto.bytes,
                    contentType = contentType,
                    updatedAt = now,
                ),
            )
        }
        persona.markPhotoAttached(now)
        return aiPersonaRepository.save(persona).toResDto()
    }

    override fun getPhoto(reqDto: AiPersonaIdReqDto): AiPersonaPhotoContent {
        val persona = findOwned(reqDto.personaId, reqDto.memberId)
        val personaId = requireNotNull(persona.id)
        val photo =
            aiPersonaPhotoRepository.findById(personaId).orElseThrow {
                ExpectedException("등록된 사진이 없습니다.", HttpStatus.NOT_FOUND)
            }
        return AiPersonaPhotoContent(bytes = photo.photoData, contentType = photo.contentType)
    }

    @Transactional
    override fun deletePhoto(reqDto: AiPersonaIdReqDto) {
        val persona = findOwned(reqDto.personaId, reqDto.memberId)
        val personaId = requireNotNull(persona.id)
        if (persona.hasPhoto) {
            aiPersonaPhotoRepository.deleteAllByPersonaIdIn(listOf(personaId))
            persona.markPhotoRemoved()
            aiPersonaRepository.save(persona)
        }
    }

    override fun findOwnedForPrompt(reqDto: AiPersonaIdReqDto): AiPersonaPromptData {
        val persona = findOwned(reqDto.personaId, reqDto.memberId)
        return AiPersonaPromptData(
            name = persona.name,
            relationLabel = persona.relationLabel,
            traits = persona.traits,
            tonePreset = persona.tonePreset,
        )
    }

    /** 회원 탈퇴 시 본인의 페르소나와 사진을 모두 삭제한다. */
    @EventListener
    @Transactional
    fun onMemberWithdrawn(event: MemberWithdrawnEvent) {
        val personas = aiPersonaRepository.findAllByMemberId(event.memberId)
        if (personas.isEmpty()) return
        val personaIds = personas.mapNotNull { it.id }
        if (personaIds.isNotEmpty()) {
            aiPersonaPhotoRepository.deleteAllByPersonaIdIn(personaIds)
        }
        aiPersonaRepository.deleteAllByMemberId(event.memberId)
    }

    // 다른 사용자의 페르소나는 존재 여부를 드러내지 않도록 404로 응답한다.
    private fun findOwned(
        personaId: Long,
        memberId: Long,
    ): AiPersona =
        aiPersonaRepository.findByIdAndMemberId(personaId, memberId)
            ?: throw ExpectedException("페르소나를 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
}
