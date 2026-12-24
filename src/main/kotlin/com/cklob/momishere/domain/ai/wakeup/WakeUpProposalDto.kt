package com.cklob.momishere.domain.ai.wakeup

import com.cklob.momishere.domain.ai.action.ActionResult
import com.fasterxml.jackson.annotation.JsonFormat
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Size
import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime

enum class ProposalStatus {
    /** 아직 답할 수 있다. 수락했는데 폰이 알람을 맞추지 못했을 때도 여기로 돌아온다. */
    OPEN,

    /** 이 일정 앞에 알람을 맞췄거나 폰이 맞추는 중이다. */
    ACCEPTED,
    DECLINED,

    /** 일정이 바뀌었거나, 깨울 시각이 지났거나, 설정이나 연동을 껐다. */
    EXPIRED,
}

data class WakeUpProposalResDto(
    val id: Long,
    @Schema(description = "OPEN일 때만 답하는 버튼을 보여 줍니다.")
    val status: ProposalStatus,
    @Schema(description = "회원 언어로 쓴 묻는 글입니다.", example = "내일 09:00에 '면접' 일정이 있어요. 07:00에 깨워 줄까요?")
    val text: String,
    val eventTitle: String,
    val eventStartAt: Instant,
    @Schema(description = "제안한 깨울 시각입니다.")
    val wakeAt: Instant,
    @Schema(description = "ACCEPTED일 때 알람의 지금 결과입니다. 그 밖에는 null입니다.")
    val action: ActionResult?,
)

data class AcceptWakeUpProposalReqDto(
    @Schema(description = "바꾼 깨울 시각(HH:mm, 한국 시간)입니다. 일정이 있는 날이고 일정보다 앞이어야 합니다. 없으면 제안한 시각입니다.", example = "07:30", type = "string")
    @field:JsonFormat(pattern = "HH:mm")
    val time: LocalTime? = null,
    @Schema(description = "이 폰에서 할 수 있는 일입니다. ALARM이 있어야 알람을 맞춥니다.")
    @field:Size(max = 20, message = "deviceCapabilities는 20개 이하여야 합니다.")
    val deviceCapabilities: List<String>? = null,
)

/** 통화 티켓에 넣는 제안. AI 서비스가 한 번 꺼내고, 좋다고 하면 [wakeAt]으로 SET_ALARM을 보낸다. */
data class CallWakeUpProposal(
    val title: String,
    val eventAt: OffsetDateTime,
    val wakeAt: OffsetDateTime,
)
