package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.chat.FindAiAnswerReqDto
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.knowhow.family.CreateFamilyRecipeReqDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeKind
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.defaultNotificationTitle
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

@Service
@Transactional(readOnly = true)
class ParentQuestionServiceImpl(
    private val parentQuestionRepository: ParentQuestionRepository,
    private val connectService: ConnectService,
    private val chatService: ChatService,
    private val familyRecipeService: FamilyRecipeService,
    private val notificationService: NotificationService,
    private val memberService: MemberService,
    private val transactionTemplate: TransactionTemplate,
) : ParentQuestionService {
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun ask(
        memberId: Long,
        reqDto: AskParentReqDto,
    ): ParentQuestionResDto = saveThenPush { saveQuestion(memberId, reqDto) }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun answer(
        memberId: Long,
        questionId: Long,
        reqDto: AnswerParentQuestionReqDto,
    ): ParentQuestionResDto = saveThenPush { saveAnswer(memberId, questionId, reqDto) }

    /** 질문·답변과 알림 이력을 함께 커밋한 뒤 트랜잭션 밖에서 푸시한다. 저장이 실패하면 푸시하지 않는다. */
    private fun saveThenPush(save: () -> Pair<ParentQuestionResDto, PushMessage?>): ParentQuestionResDto {
        val (res, push) = requireNotNull(transactionTemplate.execute { save() })
        push?.let(notificationService::sendPush)
        return res
    }

    private fun saveQuestion(
        memberId: Long,
        reqDto: AskParentReqDto,
    ): Pair<ParentQuestionResDto, PushMessage?> {
        val connections = connectService.listConnections(memberId)
        requireAskable(reqDto.parentMemberId, connections)
        val aiAnswer =
            reqDto.aiMessageId?.let {
                chatService.findShareableAiAnswer(
                    FindAiAnswerReqDto(memberId = memberId, messageId = it),
                )
            }
        val question =
            parentQuestionRepository.save(
                ParentQuestion(
                    askerMemberId = memberId,
                    parentMemberId = reqDto.parentMemberId,
                    question = reqDto.question.trim(),
                    aiAnswer = aiAnswer,
                ),
            )
        val parentLanguage = memberService.findLanguage(reqDto.parentMemberId)
        val push =
            notificationService.saveNotice(
                memberId = reqDto.parentMemberId,
                title = defaultNotificationTitle(parentLanguage),
                body =
                    when (parentLanguage) {
                        MemberLanguage.KO -> "자녀가 생활 질문을 보냈어요. 답변을 남겨 주세요."
                        MemberLanguage.EN -> "Your child sent a question. Please leave an answer."
                        MemberLanguage.JA -> "お子さんから質問が届きました。回答を残してください。"
                    },
                kind = NotificationKind.FAMILY,
                deepLink = question.id?.let { "/family/questions/$it" },
            )
        val displayName = connections.firstOrNull { it.counterpartMemberId == reqDto.parentMemberId }?.displayName
        return question.toResDto(displayName) to push
    }

    private fun saveAnswer(
        memberId: Long,
        questionId: Long,
        reqDto: AnswerParentQuestionReqDto,
    ): Pair<ParentQuestionResDto, PushMessage?> {
        val question = parentQuestionRepository.findLockedById(questionId) ?: throw questionNotFound()
        val connections = connectService.listConnections(memberId)
        val stillConnected =
            connections.any {
                it.counterpartMemberId == question.askerMemberId && it.relationType == RelationType.PARENT
            }
        requireAnswerable(memberId, question.parentMemberId, question.parentAnswer != null, stillConnected)
        val answer = reqDto.answer.trim()
        question.parentAnswer = answer
        question.answeredAt = Instant.now()
        if (reqDto.addToFamilyKnowledge) {
            question.familyRecipeId =
                familyRecipeService
                    .registerAnswerTip(
                        memberId,
                        question.askerMemberId,
                        CreateFamilyRecipeReqDto(kind = FamilyRecipeKind.TIP, title = familyTipTitle(question.question), body = answer),
                    ).id
        }
        val askerLanguage = memberService.findLanguage(question.askerMemberId)
        val push =
            notificationService.saveNotice(
                memberId = question.askerMemberId,
                title = defaultNotificationTitle(askerLanguage),
                body =
                    when (askerLanguage) {
                        MemberLanguage.KO -> "부모님이 질문에 답했어요."
                        MemberLanguage.EN -> "Your parent answered your question."
                        MemberLanguage.JA -> "親が質問に回答しました。"
                    },
                kind = NotificationKind.FAMILY,
                deepLink = question.id?.let { "/family/questions/$it" },
            )
        val displayName = connections.firstOrNull { it.counterpartMemberId == question.askerMemberId }?.displayName
        return question.toResDto(displayName) to push
    }

    @Transactional
    override fun delete(
        memberId: Long,
        questionId: Long,
    ) {
        val question =
            parentQuestionRepository.findLockedById(questionId)?.takeIf { it.askerMemberId == memberId } ?: throw questionNotFound()
        if (question.parentAnswer != null) {
            throw ExpectedException("답변이 달린 질문은 지울 수 없습니다.", HttpStatus.CONFLICT)
        }
        parentQuestionRepository.delete(question)
    }

    override fun get(
        memberId: Long,
        questionId: Long,
    ): ParentQuestionResDto {
        val question = findById(questionId)
        if (memberId != question.askerMemberId && memberId != question.parentMemberId) {
            throw questionNotFound()
        }
        val counterpartId = if (memberId == question.askerMemberId) question.parentMemberId else question.askerMemberId
        val displayName =
            connectService
                .listConnections(memberId)
                .firstOrNull { it.counterpartMemberId == counterpartId }
                ?.displayName
        return question.toResDto(displayName)
    }

    override fun listSent(memberId: Long): List<ParentQuestionResDto> {
        val displayNames = connectedDisplayNames(memberId)
        return parentQuestionRepository.findAllByAskerMemberIdOrderByIdDesc(memberId).map {
            it.toResDto(displayNames[it.parentMemberId])
        }
    }

    override fun listReceived(memberId: Long): List<ParentQuestionResDto> {
        val displayNames = connectedDisplayNames(memberId)
        return parentQuestionRepository.findAllByParentMemberIdOrderByIdDesc(memberId).map {
            it.toResDto(displayNames[it.askerMemberId])
        }
    }

    private fun connectedDisplayNames(memberId: Long): Map<Long, String?> =
        connectService.listConnections(memberId).associate { it.counterpartMemberId to it.displayName }

    private fun findById(questionId: Long): ParentQuestion =
        parentQuestionRepository.findById(questionId).orElseThrow { questionNotFound() }

    private fun questionNotFound() = ExpectedException("존재하지 않는 질문입니다.", HttpStatus.NOT_FOUND)
}
