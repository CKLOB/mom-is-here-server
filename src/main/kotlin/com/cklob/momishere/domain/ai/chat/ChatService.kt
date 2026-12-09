package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.clone.FindUsableProfileReqDto
import com.cklob.momishere.domain.knowhow.FindKnowledgeGroundingReqDto
import com.cklob.momishere.domain.knowhow.KnowledgeService
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

interface ChatService {
    /** 질문에 대한 AI 답변을 받아 질문과 답변을 함께 저장하고 답변 메시지를 돌려준다. */
    fun send(reqDto: SendChatQuestionReqDto): ChatMessageResDto

    fun queryMessages(reqDto: QueryChatMessagesReqDto): List<ChatMessageResDto>

    /** 본인 대화의 AI 답변 내용을 돌려준다. 다른 도메인이 AI 답변을 함께 보여줄 때 쓴다. */
    fun findAiAnswer(reqDto: FindAiAnswerReqDto): String
}

@Service
class ChatServiceImpl(
    private val aiConversationRepository: AiConversationRepository,
    private val aiMessageRepository: AiMessageRepository,
    private val knowledgeService: KnowledgeService,
    private val cloneService: CloneService,
    private val claudeClient: ClaudeClient,
    private val transactionTemplate: TransactionTemplate,
) : ChatService {
    // LLM 호출은 수십 초 걸릴 수 있어 트랜잭션 밖에서 하고, 저장만 트랜잭션으로 묶는다.
    override fun send(reqDto: SendChatQuestionReqDto): ChatMessageResDto {
        val history =
            reqDto.conversationId?.let {
                checkOwner(it, reqDto.memberId)
                toLlmHistory(aiMessageRepository.findTop20ByConversationIdOrderByIdDesc(it))
            } ?: emptyList()
        val documents = knowledgeService.findGrounding(FindKnowledgeGroundingReqDto(question = reqDto.question))
        // 부모가 승인한 활성 클론의 프로필만 쓴다. 해제됐거나 동의가 철회됐으면 빈 목록이라 기본 AI로 답한다.
        val family = reqDto.cloneId?.let { cloneService.findUsableProfile(FindUsableProfileReqDto(reqDto.memberId, it)) } ?: emptyList()
        val answer =
            claudeClient.ask(buildSystemPrompt(), history + LlmMessage("user", buildUserTurn(reqDto.question, documents, family)))

        return requireNotNull(
            transactionTemplate.execute {
                val conversationId =
                    reqDto.conversationId ?: requireNotNull(aiConversationRepository.save(AiConversation(memberId = reqDto.memberId)).id)
                aiMessageRepository.save(AiMessage(conversationId = conversationId, role = ChatRole.USER, content = reqDto.question))
                aiMessageRepository
                    .save(
                        AiMessage(
                            conversationId = conversationId,
                            role = ChatRole.ASSISTANT,
                            content = answer.answer,
                            sources = citedSources(documents, answer.usedSourceIds),
                            familySources = citedFamilySources(family, answer.usedProfileItemIds),
                            cloneId = reqDto.cloneId.takeIf { family.isNotEmpty() },
                            suggestedTasks = answer.suggestedTasks,
                        ),
                    ).toResDto(setOfNotNull(reqDto.cloneId))
            },
        )
    }

    @Transactional(readOnly = true)
    override fun queryMessages(reqDto: QueryChatMessagesReqDto): List<ChatMessageResDto> {
        checkOwner(reqDto.conversationId, reqDto.memberId)
        val messages = aiMessageRepository.findAllByConversationIdOrderByIdAsc(reqDto.conversationId)
        // 해제됐거나 동의가 철회된 클론은 프로필이 빈 목록이라 가족 출처를 가린다.
        val usableCloneIds =
            messages
                .mapNotNull { it.cloneId }
                .distinct()
                .filter { cloneService.findUsableProfile(FindUsableProfileReqDto(reqDto.memberId, it)).isNotEmpty() }
                .toSet()
        return messages.map { it.toResDto(usableCloneIds) }
    }

    @Transactional(readOnly = true)
    override fun findAiAnswer(reqDto: FindAiAnswerReqDto): String {
        val message =
            aiMessageRepository
                .findById(reqDto.messageId)
                .filter { it.role == ChatRole.ASSISTANT }
                .orElseThrow { ExpectedException("AI 답변을 찾을 수 없습니다.", HttpStatus.NOT_FOUND) }
        if (!aiConversationRepository.existsByIdAndMemberId(message.conversationId, reqDto.memberId)) {
            throw ExpectedException("AI 답변을 찾을 수 없습니다.", HttpStatus.NOT_FOUND)
        }
        return message.content
    }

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
