package com.cklob.momishere.domain.ai.persona

import com.cklob.momishere.domain.ai.AiStyle
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 사용자가 직접 만든 AI 페르소나. 본인만 조회·수정·삭제·사용할 수 있다. */
@Entity
@Table(name = "ai_persona")
class AiPersona(
    @Column(nullable = false)
    val memberId: Long,
    @Column(nullable = false, length = 20)
    var name: String,
    @Column(nullable = false, length = 10)
    var relationLabel: String,
    @Column(length = 500)
    var traits: String? = null,
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    var tonePreset: AiStyle? = null,
    /** 고른 기본 목소리의 키(DefaultVoiceOption.key). 고르지 않았으면 null이다. */
    @Column(length = 40)
    var voiceKey: String? = null,
    @Column(nullable = false)
    var hasPhoto: Boolean = false,
    @Column(nullable = false)
    val createdAt: Instant = Instant.now(),
    @Column(nullable = false)
    var updatedAt: Instant = createdAt,
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    fun update(
        name: String?,
        relationLabel: String?,
        traits: String?,
        traitsProvided: Boolean,
        tonePreset: AiStyle?,
        tonePresetProvided: Boolean,
        voiceKey: String?,
        now: Instant = Instant.now(),
    ) {
        if (name != null) this.name = name
        if (relationLabel != null) this.relationLabel = relationLabel
        if (traitsProvided) this.traits = traits
        if (tonePresetProvided) this.tonePreset = tonePreset
        this.voiceKey = voiceKey
        this.updatedAt = now
    }

    fun markPhotoAttached(now: Instant = Instant.now()) {
        this.hasPhoto = true
        this.updatedAt = now
    }

    fun markPhotoRemoved(now: Instant = Instant.now()) {
        this.hasPhoto = false
        this.updatedAt = now
    }
}

/** 페르소나 프로필 사진 바이너리. 목록 조회나 채팅·통화 시작 시 바이트가 딸려 오지 않도록 별도 테이블에 저장한다 (docs/adr/0022). */
@Entity
@Table(name = "ai_persona_photo")
class AiPersonaPhoto(
    @Id
    val personaId: Long,
    @Column(nullable = false)
    var photoData: ByteArray,
    @Column(nullable = false, length = 50)
    var contentType: String,
    @Column(nullable = false)
    var updatedAt: Instant = Instant.now(),
)
