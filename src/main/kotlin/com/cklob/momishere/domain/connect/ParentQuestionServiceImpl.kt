package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.chat.FindAiAnswerReqDto
import com.cklob.momishere.domain.knowhow.family.CreateFamilyRecipeReqDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeKind
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
@Transactional(readOnly = true)
class ParentQuestionServiceImpl(
    private val parentQuestionRepository: ParentQuestionRepository,
    private val connectService: ConnectService,
    private val chatService: ChatService,
    private val familyRecipeService: FamilyRecipeService,
    private val notificationService: NotificationService,
) : ParentQuestionService {
    @Transactional
    override fun ask(
        memberId: Long,
        reqDto: AskParentReqDto,
    ): ParentQuestionResDto {
        requireAskable(reqDto.parentMemberId, connectService.listConnections(memberId))
        val aiAnswer = reqDto.aiMessageId?.let { chatService.findAiAnswer(FindAiAnswerReqDto(memberId = memberId, messageId = it)) }
        val question =
            parentQuestionRepository.save(
                ParentQuestion(
                    askerMemberId = memberId,
                    parentMemberId = reqDto.parentMemberId,
                    question = reqDto.question.trim(),
                    aiAnswer = aiAnswer,
                ),
            )
        notificationService.sendNotice(
            memberId = reqDto.parentMemberId,
            title = "엄빠",
            body = "자녀가 생활 질문을 보냈어요. 답변을 남겨 주세요.",
            kind = NotificationKind.FAMILY,
            deepLink = question.id?.let { "/family/questions/$it" },
        )
        return question.toResDto()
    }

    @Transactional
    override fun answer(
        memberId: Long,
        questionId: Long,
        reqDto: AnswerParentQuestionReqDto,
    ): ParentQuestionResDto {
        val question = findById(questionId)
        val stillConnected =
            connectService.listConnections(memberId).any {
                it.counterpartMemberId == question.askerMemberId && it.relationType == RelationType.PARENT
            }
        requireAnswerable(memberId, question.parentMemberId, question.parentAnswer != null, stillConnected)
        val answer = reqDto.answer.trim()
        question.parentAnswer = answer
        question.answeredAt = Instant.now()
        if (reqDto.addToFamilyKnowledge) {
            question.familyRecipeId =
                familyRecipeService
                    .register(
                        memberId,
                        CreateFamilyRecipeReqDto(kind = FamilyRecipeKind.TIP, title = familyTipTitle(question.question), body = answer),
                    ).id
        }
        notificationService.sendNotice(
            memberId = question.askerMemberId,
            title = "엄빠",
            body = "부모님이 질문에 답했어요.",
            kind = NotificationKind.FAMILY,
            deepLink = question.id?.let { "/family/questions/$it" },
        )
        return question.toResDto()
    }

    override fun get(
        memberId: Long,
        questionId: Long,
    ): ParentQuestionResDto {
        val question = findById(questionId)
        if (memberId != question.askerMemberId && memberId != question.parentMemberId) {
            throw ExpectedException("존재하지 않는 질문입니다.", HttpStatus.NOT_FOUND)
        }
        return question.toResDto()
    }

    override fun listSent(memberId: Long): List<ParentQuestionResDto> =
        parentQuestionRepository.findAllByAskerMemberIdOrderByIdDesc(memberId).map { it.toResDto() }

    override fun listReceived(memberId: Long): List<ParentQuestionResDto> =
        parentQuestionRepository.findAllByParentMemberIdOrderByIdDesc(memberId).map { it.toResDto() }

    private fun findById(questionId: Long): ParentQuestion =
        parentQuestionRepository.findById(questionId).orElseThrow {
            ExpectedException("존재하지 않는 질문입니다.", HttpStatus.NOT_FOUND)
        }
}
