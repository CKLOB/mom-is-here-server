package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.FindUsableProfileReqDto
import com.cklob.momishere.domain.ai.context.LifeContextService
import com.cklob.momishere.domain.ai.context.isPersonal
import com.cklob.momishere.domain.ai.memory.MemoryService
import com.cklob.momishere.domain.ai.persona.AiPersonaIdReqDto
import com.cklob.momishere.domain.ai.persona.AiPersonaService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.aiObjectMapper
import com.cklob.momishere.global.ai.client.models.ChatRequest
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.ai.client.models.Problem
import com.cklob.momishere.global.ai.withLanguage
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import java.time.Instant
import java.time.temporal.ChronoUnit

interface ChatService {
    /** 질문에 대한 AI 답변을 받아 질문과 답변을 함께 저장하고 답변 메시지를 돌려준다. */
    fun send(reqDto: SendChatQuestionReqDto): ChatMessageResDto

    /** 보관 기간 내 본인 대화 목록을 최근 활동 순으로 커서 기반 조회한다. */
    fun listConversations(reqDto: ListConversationsReqDto): AiConversationListResDto

    /** 본인의 대화와 메시지를 모두 삭제한다. */
    fun deleteConversation(reqDto: DeleteConversationReqDto)

    fun queryMessages(reqDto: QueryChatMessagesReqDto): List<ChatMessageResDto>

    /** 본인 대화의 AI 답변 내용을 돌려준다. 본인이 다시 듣거나 볼 때 쓴다. */
    fun findAiAnswer(reqDto: FindAiAnswerReqDto): String

    /** [findAiAnswer]와 같지만 다른 가족에게 보여 줄 때 쓴다. 회원의 생활 정보나 통화 요약을 보고 만든 답변이면 null이다. */
    fun findShareableAiAnswer(reqDto: FindAiAnswerReqDto): String?

    /**
     * 통화가 이어받을 최근 대화를 오래된 것부터 돌려준다. 보관 기간 안에 같은 상대와 나눈 본인 대화가 없으면 빈 목록이다.
     * 넣은 답변의 근거인 가족 팁·레시피 ID는 [familyItemIds]에 담는다. 통화 요약의 근거로 남긴다.
     */
    fun findCallHistory(
        reqDto: FindCallHistoryReqDto,
        familyItemIds: MutableSet<Long> = mutableSetOf(),
    ): List<ChatTurn>
}

@Service
class ChatServiceImpl(
    private val aiConversationRepository: AiConversationRepository,
    private val aiMessageRepository: AiMessageRepository,
    private val aiStyleService: AiStyleService,
    private val cloneService: CloneService,
    private val aiPersonaService: AiPersonaService,
    private val connectService: ConnectService,
    private val memberService: MemberService,
    private val lifeContextService: LifeContextService,
    private val memoryService: MemoryService,
    private val consentService: ConsentService,
    private val familyRecipeService: FamilyRecipeService,
    private val aiServiceClient: AiServiceClient,
    private val transactionTemplate: TransactionTemplate,
    private val chatProperties: ChatProperties,
) : ChatService {
    // AI 서비스 호출은 수십 초 걸릴 수 있어 트랜잭션 밖에서 하고, 저장만 트랜잭션으로 묶는다.
    override fun send(reqDto: SendChatQuestionReqDto): ChatMessageResDto {
        val askedAt = Instant.now()
        val remember = memoryService.isActive(reqDto.memberId)
        val history =
            reqDto.conversationId?.let {
                checkOwner(it, reqDto.memberId)
                findHistoryForAi(it, reqDto.memberId)
            } ?: emptyList()
        val persona = reqDto.personaId?.let { aiPersonaService.findOwnedForPrompt(AiPersonaIdReqDto(reqDto.memberId, it)) }
        val style = persona?.tonePreset ?: aiStyleService.get(GetAiStyleReqDto(reqDto.memberId)).style
        // 부모가 승인한 활성 클론의 프로필만 쓴다. 해제됐거나 동의가 철회됐으면 프로필 없이 기본 AI로 답한다.
        val clone =
            reqDto.cloneId
                ?.let { cloneService.findUsableClone(FindUsableProfileReqDto(reqDto.memberId, it)) }
                ?.let { ChatParent(it.parentId, it.profile, it.parentLabel) }
        // 부모가 클론을 끄면 그 부모의 가족 지식도 찾지 않는다.
        val pausedParentIds = cloneService.findPausedParentIds(reqDto.memberId)
        val connections = connectService.listConnections(reqDto.memberId).filter { it.counterpartMemberId !in pausedParentIds }
        val parent = pickChatParent(clone, connections)
        val language = memberService.findLanguage(reqDto.memberId)
        val usedCloneId = reqDto.cloneId.takeIf { clone?.profile?.isNotEmpty() == true }
        val counterpart = toCounterpart(usedCloneId, reqDto.personaId)
        val familyItemIds = mutableSetOf<Long>()
        val request =
            buildChatRequest(
                reqDto.question,
                history,
                style,
                parent,
                persona?.toCustomPersona(),
                lifeContextService.build(
                    reqDto.memberId,
                    usedCloneId,
                    question = reqDto.question,
                    previousQuestion = history.firstOrNull { it.role == ChatRole.USER }?.content,
                    familyItemIds = familyItemIds,
                ),
                remember,
            )
        val result = aiServiceClient.call(reqDto.memberId) { readChat(it, request, language) }
        val family = parent?.profile.orEmpty()

        val saved =
            transactionTemplate.execute {
                val now = Instant.now()
                val title = buildConversationTitle(reqDto.question)
                val preview = buildMessagePreview(result.answer)
                // AI가 답하는 동안 페르소나를 지웠을 수 있다. 없는 ID를 넣으면 외래 키 오류로 답변까지 잃는다.
                val personaId = reqDto.personaId?.takeIf { id -> aiPersonaService.list(reqDto.memberId).any { it.id == id } }
                val conversation =
                    reqDto.conversationId?.let { id ->
                        val existing =
                            aiConversationRepository.findByIdAndMemberId(id, reqDto.memberId)
                                ?: throw ExpectedException("대화를 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
                        existing.recordActivity(
                            questionTitle = title,
                            lastMessagePreview = preview,
                            lastMessageAt = now,
                            cloneId = usedCloneId,
                            personaId = personaId,
                        )
                        aiConversationRepository.save(existing)
                    } ?: aiConversationRepository.save(
                        AiConversation(
                            memberId = reqDto.memberId,
                            title = title,
                            lastMessagePreview = preview,
                            lastMessageAt = now,
                            cloneId = usedCloneId,
                            personaId = personaId,
                            createdAt = now,
                        ),
                    )
                val conversationId = requireNotNull(conversation.id)
                aiMessageRepository.save(
                    AiMessage(conversationId = conversationId, role = ChatRole.USER, content = reqDto.question, createdAt = now),
                )
                aiMessageRepository
                    .save(
                        AiMessage(
                            conversationId = conversationId,
                            role = ChatRole.ASSISTANT,
                            content = result.answer,
                            sources = (toChatSources(result.done) + toRecipeSources(request.lifeContext)).distinct(),
                            familySources = citedFamilySources(family, result.done),
                            cloneId = usedCloneId,
                            suggestedTasks = result.done.taskCandidates.map { SuggestedTask(it.title, it.dueHint) },
                            askParent = result.done.askParent?.let { AskParentSuggestion(it.question, it.reason) },
                            counterpart = if (isSoleCounterpart(history, counterpart)) counterpart else MIXED_PREFIX + counterpart,
                            // 앞 답변에 있던 개인 정보를 다시 말할 수 있어 이어받은 대화도 함께 본다.
                            personal = request.lifeContext?.isPersonal() == true || history.any { it.personal },
                            // 이어받은 답변의 말도 다시 할 수 있어 그 근거도 함께 남긴다.
                            familyItemIds =
                                (toFamilyItemIds(result.done) + familyItemIds + history.flatMap { it.familyItemIds.orEmpty() }).distinct(),
                            createdAt = now,
                        ),
                    ).toResDto(setOfNotNull(usedCloneId), personaId)
            }
        if (remember) memoryService.remember(reqDto.memberId, askedAt, result.done.memories)
        return requireNotNull(saved)
    }

    /** 최신순. 해제했거나 삭제됐거나 동의가 철회된 클론의 답변과, 지금 쓸 수 없는 가족 팁·레시피로 만든 답변은 뺀다. 앱에 보여 주는 [queryMessages]는 그대로다. */
    private fun findHistoryForAi(
        conversationId: Long,
        memberId: Long,
    ): List<AiMessage> {
        val origins = aiMessageRepository.findAllByConversationIdAndRole(conversationId, ChatRole.ASSISTANT)
        val cloneIds = origins.mapNotNull { usedCloneId(it.cloneId, it.counterpart) }
        val usableCloneIds = findUsableCloneIds(memberId, cloneIds)
        // 클론은 자녀가 동의해야 만들 수 있다. 동의한 적이 없으면 상대를 모르는 옛 답변에도 클론의 말이 없다.
        val neverUsedClone = consentService.listConsents(memberId).none { it.consentType == ConsentType.CLONE && it.actedAt != null }
        val messages = aiMessageRepository.findTop20ByConversationIdOrderByIdDesc(conversationId)
        return dropUnusableAnswers(
            messages,
            usableCloneIds,
            // 섞인 말이 어느 클론의 것인지는 남기지 않으므로 대화에 나온 클론을 모두 쓸 수 있어야 한다.
            keepMixed = usableCloneIds.containsAll(cloneIds),
            keepUnknown = neverUsedClone,
            revokedFamily = findRevokedFamilyAnswers(memberId, conversationId, messages),
        )
    }

    /** 동의 철회, 연결 끊기, 탈퇴, 삭제로 지금 쓸 수 없는 가족 팁·레시피의 말이 들었을 수 있는 답변. */
    private fun findRevokedFamilyAnswers(
        memberId: Long,
        conversationId: Long,
        messages: List<AiMessage>,
    ): Set<AiMessage> {
        // 근거 ID를 남기기 전의 답변은 출처에 제목만 있어 누구의 글인지 모른다. 첫 가족 출처부터는 그 말이 섞였을 수 있다.
        val untrackedFrom =
            aiMessageRepository
                .findAllByConversationIdAndRoleAndFamilyItemIdsIsNullOrderByIdAsc(conversationId, ChatRole.ASSISTANT)
                .firstOrNull { answer -> answer.sources.any { it.origin == SourceOrigin.FAMILY } }
                ?.id
        val usableItemIds = familyRecipeService.findUsableIdsForAi(memberId, messages.flatMap { it.familyItemIds.orEmpty() })
        return findRevokedFamilyAnswers(messages, usableItemIds, untrackedFrom)
    }

    // SSE를 done까지 읽고 앱에는 동기 JSON으로 답한다. 스트림 도중 error 이벤트는 HTTP 오류와 같은 규칙으로 바꾼다.
    private fun readChat(
        client: RestClient,
        request: ChatRequest,
        language: MemberLanguage,
    ): ChatStreamResult =
        requireNotNull(
            client
                .post()
                .uri("/v1/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .body(withLanguage(request, language))
                .exchange { _, response ->
                    if (response.statusCode.isError) {
                        val problem = runCatching { response.bodyTo(Problem::class.java) }.getOrNull()
                        throw aiServiceClient.toException(response.statusCode.value(), problem)
                    }
                    response.body.bufferedReader().use {
                        readChatStream(
                            it,
                            aiObjectMapper,
                            { problem -> aiServiceClient.toException(problem.status, problem) },
                            ::invalidChatResponse,
                        )
                    }
                },
        )

    @Transactional(readOnly = true)
    override fun listConversations(reqDto: ListConversationsReqDto): AiConversationListResDto {
        val cursor = decodeConversationCursor(reqDto.cursor)
        val cutoff = retentionCutoff()
        val pageable = PageRequest.of(0, reqDto.size + 1)
        val fetched =
            if (cursor == null) {
                aiConversationRepository.findRecentByMemberId(reqDto.memberId, cutoff, pageable)
            } else {
                aiConversationRepository.findRecentByMemberIdBeforeCursor(
                    memberId = reqDto.memberId,
                    cutoff = cutoff,
                    cursorAt = cursor.lastMessageAt,
                    cursorId = cursor.conversationId,
                    pageable = pageable,
                )
            }
        val hasNext = fetched.size > reqDto.size
        val page = fetched.take(reqDto.size)
        val usableCloneIds = findUsableCloneIds(reqDto.memberId, page.mapNotNull { it.cloneId })
        val items = page.map { it.toSummaryResDto(usableCloneIds) }
        val nextCursor =
            if (hasNext) {
                items.lastOrNull()?.let { encodeConversationCursor(it.lastMessageAt, it.conversationId) }
            } else {
                null
            }
        return AiConversationListResDto(
            items = items,
            nextCursor = nextCursor,
            hasNext = hasNext,
        )
    }

    @Transactional
    override fun deleteConversation(reqDto: DeleteConversationReqDto) {
        val conversation =
            aiConversationRepository.findByIdAndMemberId(reqDto.conversationId, reqDto.memberId)
                ?: throw ExpectedException("대화를 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        aiMessageRepository.deleteAllByConversationId(requireNotNull(conversation.id))
        aiConversationRepository.delete(conversation)
    }

    @Transactional(readOnly = true)
    override fun queryMessages(reqDto: QueryChatMessagesReqDto): List<ChatMessageResDto> {
        val conversation =
            aiConversationRepository.findByIdAndMemberId(reqDto.conversationId, reqDto.memberId)
                ?: throw ExpectedException("대화를 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        val messages = aiMessageRepository.findAllByConversationIdOrderByIdAsc(reqDto.conversationId)
        // 해제됐거나 동의가 철회된 클론은 프로필이 빈 목록이라 가족 출처를 가린다.
        val usableCloneIds = findUsableCloneIds(reqDto.memberId, messages.mapNotNull { it.cloneId })
        return messages.map { it.toResDto(usableCloneIds, conversation.personaId) }
    }

    private fun findUsableCloneIds(
        memberId: Long,
        cloneIds: List<Long>,
    ): Set<Long> =
        cloneIds
            .distinct()
            .filter { cloneService.findUsableProfile(FindUsableProfileReqDto(memberId, it)).isNotEmpty() }
            .toSet()

    @Transactional(readOnly = true)
    override fun findAiAnswer(reqDto: FindAiAnswerReqDto): String = findOwnAnswer(reqDto).content

    @Transactional(readOnly = true)
    override fun findShareableAiAnswer(reqDto: FindAiAnswerReqDto): String? = findOwnAnswer(reqDto).takeUnless { it.personal }?.content

    private fun findOwnAnswer(reqDto: FindAiAnswerReqDto): AiMessage {
        val message =
            aiMessageRepository
                .findById(reqDto.messageId)
                .filter { it.role == ChatRole.ASSISTANT }
                .orElseThrow { ExpectedException("AI 답변을 찾을 수 없습니다.", HttpStatus.NOT_FOUND) }
        if (!aiConversationRepository.existsByIdAndMemberId(message.conversationId, reqDto.memberId)) {
            throw ExpectedException("AI 답변을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        }
        return message
    }

    @Transactional(readOnly = true)
    override fun findCallHistory(
        reqDto: FindCallHistoryReqDto,
        familyItemIds: MutableSet<Long>,
    ): List<ChatTurn> {
        val conversation =
            aiConversationRepository.findLatestWithClone(reqDto.memberId, reqDto.cloneId, retentionCutoff()) ?: return emptyList()
        val conversationId = requireNotNull(conversation.id)
        val messages = aiMessageRepository.findTop20ByConversationIdOrderByIdDesc(conversationId)
        return toCallHistory(
            messages,
            reqDto.cloneId,
            toCounterpart(reqDto.cloneId, reqDto.personaId),
            findRevokedFamilyAnswers(reqDto.memberId, conversationId, messages),
            familyItemIds,
        )
    }

    private fun retentionCutoff(): Instant = Instant.now().minus(chatProperties.retentionDays.coerceAtLeast(1), ChronoUnit.DAYS)

    // 다른 사용자의 대화는 있는지도 드러내지 않도록 404로 응답한다.
    private fun checkOwner(
        conversationId: Long,
        memberId: Long,
    ) {
        if (!aiConversationRepository.existsByIdAndMemberId(conversationId, memberId)) {
            throw ExpectedException("대화를 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        }
    }
}
