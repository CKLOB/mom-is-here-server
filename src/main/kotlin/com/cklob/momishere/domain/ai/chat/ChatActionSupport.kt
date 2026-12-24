package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.action.ActionCommand
import com.cklob.momishere.domain.ai.action.ActionKind
import com.cklob.momishere.domain.ai.action.ActionResult
import com.cklob.momishere.domain.ai.action.ActionStatus
import com.cklob.momishere.domain.ai.action.DeviceCapability
import com.cklob.momishere.domain.ai.action.MAX_ACTION_COMMANDS
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.global.ai.aiObjectMapper
import com.cklob.momishere.global.ai.client.models.PlanRequest
import com.cklob.momishere.global.ai.withLanguage
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import java.util.UUID
import com.cklob.momishere.global.ai.client.models.ActionResult as AiActionResult

/** AI 서비스 `/v1/actions/plan`의 응답. 생성 모델로 읽으면 모르는 `kind` 하나에 전체가 실패하므로 server의 명령으로 바로 읽는다. */
data class ActionPlan(
    val commands: List<ActionCommand>,
    /** 한 번에 시킨 일이 많아 뒤의 것을 뺐는지. 이 값이 없던 AI 서비스면 false다. */
    val truncated: Boolean = false,
)

/** 이번 말이 시킨 일의 결과. [truncated]면 뒤에 말한 일은 [results]에 없고 하지도 않았다. */
data class ActionOutcome(
    val results: List<ActionResult> = emptyList(),
    val truncated: Boolean = false,
)

/** plan이 실패해 무엇을 시켰는지 모를 때의 결과. AI와 앱은 모르는 kind를 하지 않은 것으로 다룬다. */
val PLAN_FAILED = ActionResult("UNKNOWN", ActionStatus.FAILED, "말한 일을 알아듣지 못해서 아무것도 하지 않았어요. 다시 말해 주세요.")

/** 폰 명령을 아는 앱일 때만 `deviceCapabilities`를 넣는다. 없으면 AI는 폰 명령을 만들지 않는다. */
fun toPlanBody(
    request: PlanRequest,
    language: MemberLanguage,
    capabilities: Set<DeviceCapability>?,
): ObjectNode =
    withLanguage(request, language).apply {
        if (capabilities != null) set<ArrayNode>("deviceCapabilities", aiObjectMapper.valueToTree(capabilities))
    }

private const val TRUNCATED_LINE = "한 번에 ${MAX_ACTION_COMMANDS}개까지만 할 수 있어서 나머지는 아직 하지 못했어요. 다시 말해 주세요."

private val ORDER =
    Regex(
        // 넣어 줘, 지워 주세요, 부탁해
        "줘|주세요|주라|줄래|줄\\s*수|부탁" +
            // 추가해, 완료!
            "|(?:추가|등록|저장|기록|예약|삭제|취소|변경|수정|완료|체크|표시|연기)\\s*(?:해(?![서도])|[.!~]|$)" +
            // 우유 빼, 금요일로 미뤄
            "|(?:넣어|적어|지워|빼|옮겨|미뤄|바꿔|되돌려|올려|보내|고쳐|물어봐)(?:라|요)?\\s*(?:[.!~]|$)" +
            "|\\b(?:add|put|set|schedule|remind|delete|remove|cancel|move|postpone|reschedule|change|rename|mark|undo|send|please)\\b" +
            "|\\bcheck\\s+off\\b" +
            "|て(?:ください|くれ|ね|[。!！]|$)|お願い|(?:追加|登録|削除|キャンセル|変更|完了|延期)(?:して|[。!！]|$)",
        RegexOption.IGNORE_CASE,
    )

/**
 * 분명히 시킨 말인지. 하지 못한 일을 알릴지만 정하고, 실행에는 쓰지 않는다.
 * ponytail: 낱말 규칙이라 돌려 말한 부탁은 놓친다. 놓치면 결과 없이 지금처럼 답한다.
 */
fun isClearOrder(question: String): Boolean = ORDER.containsMatchIn(question)

/**
 * 답변과 앱에 알릴 결과. "주말에 등산 갔다 왔어" 같은 지난 이야기도 AI는 다 했다는 말로 보고 명령을 만든다.
 * 분명히 시킨 말이 아니고 목록에도 없으면 시킨 일이 아니었던 것으로 보고 뺀다.
 */
fun toToldResults(
    question: String,
    results: List<ActionResult>,
): List<ActionResult> =
    if (isClearOrder(question)) {
        results
    } else {
        results.filterNot { it.status == ActionStatus.NOT_FOUND && it.kind in REPORT_KINDS }
    }

private val REPORT_KINDS =
    setOf(ActionKind.COMPLETE_TASK, ActionKind.CHECK_SHOPPING, ActionKind.CHECK_GUIDE_ITEM, ActionKind.PAY_BILL).map { it.name }

/** AI는 [ActionResult.actionId]를 쓰지 않아 보내지 않는다. */
fun ActionResult.toAiResult() = AiActionResult(kind = kind, status = status.name, text = text, undoable = undoable, candidates = candidates)

/** 답변을 만들지 못했을 때 결과의 글로 만드는 답. */
fun buildActionAnswer(outcome: ActionOutcome): String {
    val lines =
        outcome.results.map { it.text + if (it.candidates.isEmpty()) "" else it.candidates.joinToString(prefix = " (", postfix = ")") }
    return (if (outcome.truncated) lines + TRUNCATED_LINE else lines).joinToString("\n")
}

/**
 * 같은 요청을 두 번 실행하지 않는 데 쓰는 값. 앱이 requestId를 보내면 그 값이다.
 * 없으면 대화의 마지막 메시지와 질문으로 만든다. 앞 요청의 답변이 저장되기 전에 온 같은 질문은 다시 보낸 것이고, 저장된 뒤에 온 것은 새로 시킨 말이다.
 * 새 대화의 첫 질문은 둘을 구분할 근거가 없어 막지 않는다.
 */
fun toActionRequestKey(
    reqDto: SendChatQuestionReqDto,
    lastMessageId: Long?,
): String =
    when {
        reqDto.requestId != null -> "chat:${reqDto.requestId}"
        lastMessageId != null -> "chat-after:$lastMessageId:${reqDto.question.hashCode()}"
        else -> "chat-new:${UUID.randomUUID()}"
    }
