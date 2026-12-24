package com.cklob.momishere.domain.ai.persona

import com.cklob.momishere.domain.ai.call.CallPersona
import com.cklob.momishere.domain.ai.call.relationGroupFor
import com.cklob.momishere.domain.ai.voice.DefaultVoiceProperties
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
    private val defaultVoices: DefaultVoiceProperties,
) : AiPersonaService {
    @Transactional
    override fun create(reqDto: CreateAiPersonaReqDto): AiPersonaResDto {
        val name = normalizeRequiredText(reqDto.name, "이름", MAX_PERSONA_NAME_LENGTH)
        val relationLabel = normalizeRequiredText(reqDto.relationLabel, "관계 호칭", MAX_PERSONA_RELATION_LABEL_LENGTH)
        val traits = normalizeOptionalTraits(reqDto.traits)
        val voiceKey = reqDto.voiceKey?.let(::selectableVoiceKey)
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
                    voiceKey = voiceKey,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        return saved.toResDto(defaultVoices)
    }

    override fun list(memberId: Long): List<AiPersonaResDto> =
        aiPersonaRepository.findAllByMemberIdOrderByCreatedAtAscIdAsc(memberId).map { it.toResDto(defaultVoices) }

    override fun get(reqDto: AiPersonaIdReqDto): AiPersonaResDto = findOwned(reqDto.personaId, reqDto.memberId).toResDto(defaultVoices)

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
            voiceKey =
                if (reqDto.voiceKey != null) {
                    selectableVoiceKey(reqDto.voiceKey)
                } else {
                    persona.voiceKey?.takeIf { relationLabel == null || suitsNewRelation(it, persona.relationLabel, relationLabel) }
                },
        )
        return aiPersonaRepository.save(persona).toResDto(defaultVoices)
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
        return aiPersonaRepository.save(persona).toResDto(defaultVoices)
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
            voiceKey = persona.voiceKey,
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

    /** 빈 문자열은 기본 음성으로 되돌린다는 뜻이라 null이다. */
    private fun selectableVoiceKey(raw: String): String? {
        val key = raw.trim().ifEmpty { return null }
        return defaultVoices.find(key)?.key ?: throw ExpectedException("고를 수 없는 목소리입니다. 목록에서 다시 골라 주세요.", HttpStatus.BAD_REQUEST)
    }

    /**
     * 엄마를 아빠로(또는 할머니를 손주 쪽 형오빠로) 바꿨는데 안 어울리는 목소리가 남지 않게 한다.
     * 같은 관계로 바꾸거나, 고른 목소리가 그 관계로 나눠 둔 목소리거나, 관계로 나누지 않은 목소리인데
     * persona(엄마·아빠)가 맞으면 유지한다.
     */
    private fun suitsNewRelation(
        voiceKey: String,
        oldLabel: String,
        newLabel: String,
    ): Boolean {
        val group = relationGroupFor(newLabel, CallPersona.MOM)
        if (group == relationGroupFor(oldLabel, CallPersona.MOM)) return true
        val option = defaultVoices.find(voiceKey) ?: return false
        return option.relation == group || (option.relation == null && option.persona == group.persona)
    }

    // 다른 사용자의 페르소나는 존재 여부를 드러내지 않도록 404로 응답한다.
    private fun findOwned(
        personaId: Long,
        memberId: Long,
    ): AiPersona =
        aiPersonaRepository.findByIdAndMemberId(personaId, memberId)
            ?: throw ExpectedException("페르소나를 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
}
