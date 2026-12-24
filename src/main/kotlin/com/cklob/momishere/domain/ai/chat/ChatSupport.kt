package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.clone.CloneProfileItem
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.ai.clone.buildParentProfile
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.isCounterpartParent
import com.cklob.momishere.global.ai.client.models.AskParent
import com.cklob.momishere.global.ai.client.models.ChatDelta
import com.cklob.momishere.global.ai.client.models.ChatRequest
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.ai.client.models.CustomPersona
import com.cklob.momishere.global.ai.client.models.LifeContext
import com.cklob.momishere.global.ai.client.models.MemoryFact
import com.cklob.momishere.global.ai.client.models.Problem
import com.cklob.momishere.global.ai.client.models.ProfileSource
import com.cklob.momishere.global.ai.client.models.TaskCandidate
import com.cklob.momishere.global.exception.ExpectedException
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.http.HttpStatus
import java.io.BufferedReader
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Base64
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
    /** 회원이 이번 질문에서 말한 오래가는 생활 사실. 부탁했을 때만 온다. */
    val memories: List<MemoryFact> = emptyList(),
    /** 웹에서 찾은 글의 출처. 앱이 열어도 되는 주소만 있다. */
    val web: List<ChatSource> = emptyList(),
    /** AI가 웹에서 찾았는지. 찾았지만 쓸 출처가 없거나 실패해도 true다. 하루 횟수를 센다. */
    val searched: Boolean = false,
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
    // 웹 출처는 제목과 주소만 있다. origin은 없어도 된다.
    val web = sources.filter { it.path("origin").asText(WEB_ORIGIN) == WEB_ORIGIN }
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
        // 모양이 달라도 답변은 살린다. 틀린 값은 저장할 때 버린다.
        memories = root.path("memories").map { MemoryFact(it.path("kind").asText(""), it.path("value").asText("")) },
        web =
            web
                .mapNotNull {
                    toWebSource(
                        it.path("title").asText(""),
                        it.path("url").asText(""),
                    )
                }.distinctBy { it.url }
                .take(MAX_WEB_SOURCES),
        searched = web.isNotEmpty() || root.path("searched").asBoolean(false),
    )
}

private const val WEB_ORIGIN = "web"
private const val MAX_WEB_SOURCES = 3
private const val MAX_WEB_TITLE_LENGTH = 200
private const val MAX_WEB_URL_LENGTH = 2000

/** 앱이 그대로 여는 주소라 http(s)가 아니거나, 너무 길거나, 다른 사이트처럼 보이게 앞에 계정을 붙인 주소는 버린다. */
private fun toWebSource(
    title: String,
    url: String,
): ChatSource? {
    val uri = url.takeIf { it.length <= MAX_WEB_URL_LENGTH }?.let { runCatching { URI(it) }.getOrNull() } ?: return null
    val openable = uri.scheme?.lowercase() in setOf("http", "https") && uri.userInfo == null
    val host = uri.host?.takeIf { openable } ?: return null
    return ChatSource(
        title = normalizeSingleLine(title, MAX_WEB_TITLE_LENGTH).ifEmpty { host },
        name = "",
        url = url,
        origin = SourceOrigin.WEB,
    )
}

/** AI 서비스 `/v1/chat`이 SSE로 보낸 결과. delta를 이어 붙인 답변과 `done` 이벤트다. */
data class ChatStreamResult(
    val answer: String,
    val done: ChatDoneEvent,
    /** AI가 만든 답변인지. 실행 결과의 글로 대신한 답이면 false다. */
    val byAi: Boolean = true,
)

// AI 서비스 ChatTurn.content 상한
private const val MAX_TURN_LENGTH = 4000

// 통화가 이어받는 AI 답변의 상한. 무슨 말을 했는지만 알면 된다.
private const val MAX_CALL_ANSWER_LENGTH = 300

private const val FAMILY_RECIPE = "가족 레시피"

/** 대화에 쓰는 부모. 클론을 쓸 수 있으면 그 클론의 부모와 승인된 프로필, 아니면 가장 먼저 연결된 부모(프로필 없음)다. */
data class ChatParent(
    val memberId: Long,
    val profile: List<CloneProfileItem>,
    /** 클론의 부모 호칭. 프로필을 보내지 않는 부모는 null이다. */
    val label: ParentLabel? = null,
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

fun buildChatRequest(
    question: String,
    history: List<AiMessage>,
    style: AiStyle,
    parent: ChatParent?,
    customPersona: CustomPersona? = null,
    lifeContext: LifeContext? = null,
    remember: Boolean = false,
    acted: ActionOutcome = ActionOutcome(),
    canSearch: Boolean = false,
): ChatRequest =
    ChatRequest(
        message = question,
        style = style.toAiStyle(),
        history = toChatTurns(history),
        parentProfile = parent?.label?.let { buildParentProfile(it, parent.profile) },
        familyId = parent?.memberId?.toString(),
        customPersona = customPersona,
        lifeContext = lifeContext,
        remember = true.takeIf { remember },
        actionResults = acted.results.map { it.toAiResult() }.ifEmpty { null },
        actionsTruncated = true.takeIf { acted.truncated },
        canSearch = true.takeIf { canSearch },
    )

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

/** 다른 상대의 답변을 이어받아 그 말이 섞였을 수 있는 답변의 [AiMessage.counterpart] 앞에 붙인다. 자기 상대는 뒤에 그대로 남긴다. */
const val MIXED_PREFIX = "MIXED/"

/**
 * 답변한 상대를 [AiMessage.counterpart]에 담을 값. 클론이 삭제되면 메시지의 cloneId는 null이 되므로,
 * 페르소나와 클론을 함께 썼으면 둘 다 남겨 클론 없이 한 답변과 섞이지 않게 한다.
 */
fun toCounterpart(
    cloneId: Long?,
    personaId: Long?,
): String =
    listOfNotNull(personaId?.let { "PERSONA:$it" }, cloneId?.let { "CLONE:$it" })
        .joinToString("/")
        .ifEmpty { "DEFAULT" }

/** 답변에 쓴 부모 클론 ID. 클론이 삭제되면 메시지의 cloneId는 null이 되지만 [counterpart]에는 남는다. 쓰지 않았거나 모르면 null이다. */
fun usedCloneId(
    cloneId: Long?,
    counterpart: String?,
): Long? = cloneId ?: counterpart?.substringAfter("CLONE:", "")?.toLongOrNull()

/**
 * AI에 보낼 이력에서 더는 쓸 수 없는 클론의 답변과 [revokedFamily]([findRevokedFamilyAnswers])를 뺀다. 다른 상대의 말이 섞인 답변은 [keepMixed]일 때만,
 * 상대를 모르는 옛 답변은 [keepUnknown]일 때만 넣는다. 사용자의 질문은 남긴다. AI가 지난 질문에서도 위험 신호를 찾는다.
 */
fun dropUnusableAnswers(
    history: List<AiMessage>,
    usableCloneIds: Set<Long>,
    keepMixed: Boolean,
    keepUnknown: Boolean,
    revokedFamily: Set<AiMessage>,
): List<AiMessage> =
    history.filter { message ->
        val counterpart = message.counterpart
        val cloneId = usedCloneId(message.cloneId, counterpart)
        when {
            message.role == ChatRole.USER -> true
            cloneId != null && cloneId !in usableCloneIds -> false
            message in revokedFamily -> false
            counterpart == null -> keepUnknown
            counterpart.startsWith(MIXED_PREFIX) -> keepMixed
            else -> true
        }
    }

/**
 * [messages]에서 지금 쓸 수 없는 가족 팁·레시피의 말이 들었거나 그럴 수 있는 답변.
 * 근거 ID가 없던 때의 답변은 [untrackedFrom]번부터 누구의 글이 들었는지 모른다. 이런 답변이 없으면 null이다.
 */
fun findRevokedFamilyAnswers(
    messages: List<AiMessage>,
    usableItemIds: Set<Long>,
    untrackedFrom: Long?,
): Set<AiMessage> =
    messages
        .filter { message ->
            val itemIds = message.familyItemIds
            when {
                message.role == ChatRole.USER -> false
                itemIds != null -> !usableItemIds.containsAll(itemIds)
                else -> untrackedFrom != null && requireNotNull(message.id) >= untrackedFrom
            }
        }.toSet()

/** 이어받은 [history]에 다른 상대나 누구인지 모르는 답변이 있으면 그 말이 섞일 수 있다. 이런 답변은 통화가 이어받지 않는다. */
fun isSoleCounterpart(
    history: List<AiMessage>,
    counterpart: String,
): Boolean = history.none { it.role == ChatRole.ASSISTANT && it.counterpart != counterpart }

/**
 * 통화가 이어받을 이력. 이번 통화와 같은 상대([cloneId])가 답한 질문만 오래된 순으로 남긴다.
 *
 * AI 답변은 [counterpart]가 같고 [revokedFamily]([findRevokedFamilyAnswers])가 아닐 때만 줄여서 넣는다. 다른 상대가 한 말을 이번 상대가 한 말처럼 이어받지 않게 한다.
 * 넣은 답변의 근거 ID는 [familyItemIds]에 담는다.
 */
fun toCallHistory(
    newestFirst: List<AiMessage>,
    cloneId: Long?,
    counterpart: String,
    revokedFamily: Set<AiMessage>,
    familyItemIds: MutableSet<Long>,
): List<ChatTurn> =
    newestFirst
        .zipWithNext()
        .filter { (answer, question) ->
            answer.role == ChatRole.ASSISTANT && answer.cloneId == cloneId && question.role == ChatRole.USER
        }.reversed()
        .flatMap { (answer, question) ->
            listOfNotNull(
                ChatTurn(role = ChatTurn.Role.USER, content = question.content.take(MAX_TURN_LENGTH)),
                answer
                    .takeIf { it.counterpart == counterpart && it !in revokedFamily }
                    ?.also { familyItemIds += it.familyItemIds.orEmpty() }
                    ?.let { ChatTurn(role = ChatTurn.Role.ASSISTANT, content = it.content.take(MAX_CALL_ANSWER_LENGTH)) },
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
                name = if (it.kind == AiFamilySource.Kind.TIP) "가족 팁" else FAMILY_RECIPE,
                url = "",
                origin = SourceOrigin.FAMILY,
            )
        }

/** 질문을 보고 server가 본문까지 넘긴 가족 레시피. AI가 색인에서 찾은 것과 같은 모양으로 만들어 겹치면 하나로 합칠 수 있다. */
fun toRecipeSources(lifeContext: LifeContext?): List<ChatSource> =
    lifeContext?.lookup?.recipes.orEmpty().map {
        ChatSource(title = it.title, name = FAMILY_RECIPE, url = "", origin = SourceOrigin.FAMILY)
    }

/** AI가 답변의 근거로 찾은 가족 팁·레시피의 ID. 읽을 수 없는 ID는 없는 글(0)로 남겨 다음 이력에서 빠지게 한다. */
fun toFamilyItemIds(done: ChatDoneEvent): List<Long> = done.family.map { it.id.toLongOrNull() ?: 0L }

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

/** 지금 쓸 수 있는 클론만 ID를 노출한다. 해제됐거나 동의가 철회된 클론은 null로 내린다. */
fun visibleCloneId(
    cloneId: Long?,
    usableCloneIds: Set<Long>,
): Long? = cloneId?.takeIf { it in usableCloneIds }

private const val MAX_CONVERSATION_TITLE_LENGTH = 50
private const val MAX_MESSAGE_PREVIEW_LENGTH = 100
private val WHITESPACE_REGEX = Regex("\\s+")

/** 첫 질문을 한 줄로 정리해 대화 제목으로 만든다. */
fun buildConversationTitle(question: String): String = normalizeSingleLine(question, MAX_CONVERSATION_TITLE_LENGTH)

/** 마지막 메시지를 한 줄로 정리해 목록 미리보기로 만든다. */
fun buildMessagePreview(content: String): String = normalizeSingleLine(content, MAX_MESSAGE_PREVIEW_LENGTH)

private fun normalizeSingleLine(
    text: String,
    maxLength: Int,
): String = text.trim().replace(WHITESPACE_REGEX, " ").take(maxLength)

/** 최근 활동 순(lastMessageAt DESC, id DESC) 커서 페이징용 커서 값. */
data class ConversationCursor(
    val lastMessageAt: Instant,
    val conversationId: Long,
)

fun encodeConversationCursor(
    lastMessageAt: Instant,
    conversationId: Long,
): String =
    Base64
        .getUrlEncoder()
        .withoutPadding()
        .encodeToString("${lastMessageAt.epochSecond}:${lastMessageAt.nano}:$conversationId".toByteArray(StandardCharsets.UTF_8))

fun decodeConversationCursor(cursor: String?): ConversationCursor? {
    if (cursor.isNullOrBlank()) return null
    val raw =
        runCatching { String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8) }
            .getOrElse { throw invalidCursorException() }
    val parts = raw.split(":")
    if (parts.size != 3) throw invalidCursorException()
    val epochSecond = parts[0].toLongOrNull() ?: throw invalidCursorException()
    val nano = parts[1].toIntOrNull()?.takeIf { it in 0..999_999_999 } ?: throw invalidCursorException()
    val conversationId = parts[2].toLongOrNull()?.takeIf { it >= 1L } ?: throw invalidCursorException()
    return ConversationCursor(
        lastMessageAt = Instant.ofEpochSecond(epochSecond, nano.toLong()),
        conversationId = conversationId,
    )
}

private fun invalidCursorException() = ExpectedException("올바르지 않은 cursor 형식입니다.", HttpStatus.BAD_REQUEST)
