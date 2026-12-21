package com.cklob.momishere.domain.ai.persona

import org.springframework.data.jpa.repository.JpaRepository

interface AiPersonaRepository : JpaRepository<AiPersona, Long> {
    fun findAllByMemberIdOrderByCreatedAtAscIdAsc(memberId: Long): List<AiPersona>

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): AiPersona?

    fun countByMemberId(memberId: Long): Long

    fun findAllByMemberId(memberId: Long): List<AiPersona>

    fun deleteAllByMemberId(memberId: Long)
}

interface AiPersonaPhotoRepository : JpaRepository<AiPersonaPhoto, Long> {
    fun deleteAllByPersonaIdIn(personaIds: Collection<Long>)
}
