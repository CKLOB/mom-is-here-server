package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.clone.CloneProfileItem
import com.cklob.momishere.domain.ai.clone.ProfileCategory
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.isCounterpartParent
import com.cklob.momishere.global.ai.client.models.AskParent
import com.cklob.momishere.global.ai.client.models.ChatDelta
import com.cklob.momishere.global.ai.client.models.ChatRequest
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.ai.client.models.ParentProfile
import com.cklob.momishere.global.ai.client.models.ParentProfileItem
import com.cklob.momishere.global.ai.client.models.Problem
import com.cklob.momishere.global.ai.client.models.ProfileSource
import com.cklob.momishere.global.ai.client.models.TaskCandidate
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.http.HttpStatus
import java.io.BufferedReader
import com.cklob.momishere.global.ai.client.models.ChatSource as AiChatSource
import com.cklob.momishere.global.ai.client.models.FamilySource as AiFamilySource

/**
 * SSE `done` 이벤트. 생성 모델 ChatDone은 sources의 origin별 하위 타입을 읽지 못해(생성기가 인터페이스를 구현하지 않는다) 직접 읽는다.
 */
data class ChatDoneEvent(
    val common: List<AiChatSource>,
    val family: List<AiFamilySource>,
    val profile: List<ProfileSource>,
    val taskCandidates: List<TaskCandidate>,
    val askParent: AskParent?,
)

fun parseChatDone(
    data: String,
    objectMapper: ObjectMapper,
): ChatDoneEvent {
    val root = objectMapper.readTree(data)
    val sources = root.path("sources").toList()

    fun <T> of(
        origin: String,
        type: Class<T>,
    ) = sources.filter { it.path("origin").asText() == origin }.map { objectMapper.treeToValue(it, type) }
    return ChatDoneEvent(
        common = of("common", AiChatSource::class.java),
        family = of("family", AiFamilySource::class.java),
        profile = of("parentProfile", ProfileSource::class.java),
        taskCandidates = root.path("taskCandidates").map { objectMapper.treeToValue(it, TaskCandidate::class.java) },
        askParent =
            root
                .path(
                    "askParent",
                ).takeIf { !it.isNull && !it.isMissingNode }
                ?.let { objectMapper.treeToValue(it, AskParent::class.java) },
    )
}

/** AI 서비스 `/v1/chat`이 SSE로 보낸 결과. delta를 이어 붙인 답변과 `done` 이벤트다. */
data class ChatStreamResult(
    val answer: String,
    val done: ChatDoneEvent,
)

// AI 서비스 ChatTurn.content 상한
private const val MAX_TURN_LENGTH = 4000

/** 대화에 쓰는 부모. 클론을 쓸 수 있으면 그 클론의 부모와 승인된 프로필, 아니면 가장 먼저 연결된 부모(프로필 없음)다. */
data class ChatParent(
    val memberId: Long,
    val profile: List<CloneProfileItem>,
)

/** ADR 0015 열린 질문 1: 자녀에게 부모가 둘이어도 요청마다 부모 한 명을 고른다. */
fun pickChatParent(
    usableClone: ChatParent?,
    connections: List<ConnectionResDto>,
): ChatParent? =
    usableClone
        ?: connections
            .filter { it.isCounterpartParent() }
            .minByOrNull { it.id }
            ?.let { ChatParent(it.counterpartMemberId, emptyList()) }

fun AiStyle.toAiStyle(): ChatRequest.Style =
    when (this) {
        AiStyle.GENTLE -> ChatRequest.Style.GENTLE
        AiStyle.METICULOUS -> ChatRequest.Style.THOROUGH
        AiStyle.CHEERFUL -> ChatRequest.Style.CHEERFUL
        AiStyle.PRACTICAL -> ChatRequest.Style.PRACTICAL
    }

// ponytail: 서버는 부모의 성별을 모른다. 호칭은 '엄마'로 고정한다. 회원 프로필에 부모 호칭이 생기면 거기서 가져온다.
private val PARENT_LABEL = ParentProfile.Label.엄마

fun buildChatRequest(
    question: String,
    history: List<AiMessage>,
    style: AiStyle,
    parent: ChatParent?,
): ChatRequest =
    ChatRequest(
        message = question,
        style = style.toAiStyle(),
        history = toChatTurns(history),
        parentProfile = parent?.profile?.takeIf { it.isNotEmpty() }?.let(::toParentProfile),
        familyId = parent?.memberId?.toString(),
    )

private fun toParentProfile(items: List<CloneProfileItem>): ParentProfile {
    fun of(category: ProfileCategory) =
        items.filter { it.category == category }.map {
            ParentProfileItem(
                id = it.id.toString(),
                text = it.summary,
                quotes = listOf(it.quote),
            )
        }
    return ParentProfile(
        label = PARENT_LABEL,
        lifestyleTips = of(ProfileCategory.LIFESTYLE),
        advice = of(ProfileCategory.ADVICE),
        expressionTraits = of(ProfileCategory.EXPRESSION),
    )
}

/** 최신순 메시지를 오래된 순 대화 이력으로 바꾼다. 이력은 사용자 질문으로 시작해야 하므로 맨 앞의 AI 답변은 뺀다. */
fun toChatTurns(newestFirst: List<AiMessage>): List<ChatTurn> =
    newestFirst
        .reversed()
        .dropWhile { it.role == ChatRole.ASSISTANT }
        .map {
            ChatTurn(
                role = if (it.role == ChatRole.USER) ChatTurn.Role.USER else ChatTurn.Role.ASSISTANT,
                content = it.content.take(MAX_TURN_LENGTH),
            )
        }

/**
 * SSE를 `done`까지 읽는다. `delta`를 이어 붙여 답변으로 삼고, `error` 이벤트는 [toException]으로 바꿔 던진다.
 * `done` 없이 끝났거나 답변이 비어 있으면 502다.
 */
fun readChatStream(
    reader: BufferedReader,
    objectMapper: ObjectMapper,
    toException: (Problem) -> ExpectedException,
    invalid: () -> ExpectedException,
): ChatStreamResult {
    val answer = StringBuilder()
    var done: ChatDoneEvent? = null
    forEachSseEvent(reader) { event, data ->
        when (event) {
            "delta" -> answer.append(objectMapper.readValue(data, ChatDelta::class.java).text)
            "done" -> done = parseChatDone(data, objectMapper)
            "error" -> throw toException(objectMapper.readValue(data, Problem::class.java))
        }
        done == null
    }
    val finished = done
    if (finished == null || answer.isBlank()) throw invalid()
    return ChatStreamResult(answer.toString(), finished)
}

/** SSE 이벤트를 하나씩 넘긴다. [onEvent]가 false를 돌려주면 멈춘다. data가 여러 줄이면 줄바꿈으로 잇는다. */
private fun forEachSseEvent(
    reader: BufferedReader,
    onEvent: (event: String, data: String) -> Boolean,
) {
    var event = "message"
    val data = StringBuilder()
    for (line in reader.lineSequence()) {
        when {
            line.isEmpty() -> {
                if (data.isNotEmpty() && !onEvent(event, data.toString())) return
                event = "message"
                data.clear()
            }
            line.startsWith("event:") -> event = line.removePrefix("event:").trim()
            line.startsWith("data:") -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.removePrefix("data:").removePrefix(" "))
            }
        }
    }
    if (data.isNotEmpty()) onEvent(event, data.toString())
}

/** AI 서비스가 근거로 준 공통 지식과 가족 팁·레시피를 출처로 바꾼다. 부모 프로필 출처는 [citedFamilySources]가 맡는다. */
fun toChatSources(done: ChatDoneEvent): List<ChatSource> =
    done.common.map { ChatSource(title = it.title, name = it.sourceName, url = it.sourceUrl) } +
        done.family.map {
            ChatSource(
                title = it.title,
                name = if (it.kind == AiFamilySource.Kind.TIP) "가족 팁" else "가족 레시피",
                url = "",
                origin = SourceOrigin.FAMILY,
            )
        }

/** AI 답변이 쓴 부모 프로필 항목만 출처로 남긴다. 보낸 프로필에 없는 id는 버린다. 부모가 승인한 원문 인용만 담는다. */
fun citedFamilySources(
    family: List<CloneProfileItem>,
    done: ChatDoneEvent,
): List<FamilySource> {
    val usedIds = done.profile.map { it.id }.toSet()
    return family
        .filter { it.id.toString() in usedIds }
        .map { FamilySource(category = it.category, quote = it.quote) }
}

fun invalidChatResponse() = ExpectedException("AI 답변을 받지 못했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)

/**
 * 지금 쓸 수 있는 클론을 근거로 한 메시지만 가족 출처를 보여 준다.
 * 클론을 해제했거나 부모·자녀가 동의를 철회했거나, 근거 클론을 모르는 메시지는 가린다.
 */
fun visibleFamilySources(
    cloneId: Long?,
    familySources: List<FamilySource>,
    usableCloneIds: Set<Long>,
): List<FamilySource> = if (cloneId != null && cloneId in usableCloneIds) familySources else emptyList()
