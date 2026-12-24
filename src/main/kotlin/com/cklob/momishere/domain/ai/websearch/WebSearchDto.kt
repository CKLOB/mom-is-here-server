package com.cklob.momishere.domain.ai.websearch

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotNull

data class UpdateWebSearchSettingReqDto(
    @Schema(description = "채팅과 통화에서 웹을 찾아 답해도 되는지입니다.")
    @field:NotNull(message = "enabled는 필수입니다.")
    val enabled: Boolean?,
)

data class WebSearchSettingResDto(
    @Schema(description = "회원의 설정입니다. 바꾼 적이 없으면 true입니다.")
    val enabled: Boolean,
    @Schema(description = "서버가 이 기능을 켰는지입니다. false면 enabled와 관계없이 찾지 않으므로 앱은 설정을 보여 주지 않습니다.")
    val available: Boolean,
)
