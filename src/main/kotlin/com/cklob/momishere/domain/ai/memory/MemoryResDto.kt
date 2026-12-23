package com.cklob.momishere.domain.ai.memory

import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

data class MemoryResDto(
    val memoryId: Long,
    @field:Schema(description = "종류. 새 값이 늘어날 수 있습니다.")
    val kind: MemoryKind,
    @field:Schema(description = "음식이나 물건 이름", example = "오이")
    val value: String,
    @field:Schema(description = "그대로 보여 줄 수 있는 문장", example = "못 먹거나 안 먹는 음식: 오이")
    val text: String,
    val rememberedAt: Instant,
)
