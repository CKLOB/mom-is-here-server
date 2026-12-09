package com.cklob.momishere.domain.ai

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "ai_style_setting")
class AiStyleSetting(
    @Id
    val memberId: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var style: AiStyle,
)
