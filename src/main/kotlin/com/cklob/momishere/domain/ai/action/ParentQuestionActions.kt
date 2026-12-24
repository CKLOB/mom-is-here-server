package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.connect.AnswerParentQuestionReqDto
import com.cklob.momishere.domain.connect.AskParentReqDto
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.ParentQuestionResDto
import com.cklob.momishere.domain.connect.ParentQuestionService
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.connect.isCounterpartParent
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import jakarta.validation.Validator
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.time.Instant

/** 부모님께 질문하기와 받은 질문에 답하기. 둘 다 남에게 전달되어 받는 사람과 내용을 먼저 확인받는다. */
@Component
class ParentQuestionActions(
    // ParentQuestionService → ChatService → AiActionService로 다시 이어진다.
    @param:Lazy private val parentQuestionService: ParentQuestionService,
    private val people: ActionPeople,
    private val consentService: ConsentService,
    private val validator: Validator,
) : ActionHandler {
    override val type = ActionTargetType.QUESTION

    /** 답을 기다리는 질문이 하나뿐이면 무엇인지 말하지 않아도 된다. */
    override fun isNamed(command: ParsedCommand) = true

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val waiting = findAnswerable(memberId).filter { (question, _) -> question.parentAnswer == null }
        if (waiting.isEmpty()) throw ActionStop(ActionStatus.NOT_FOUND, "답을 기다리는 질문이 없어요.")
        val askers = waiting.map { it.second }.distinct()
        val picked = command.person?.let { people.pick(memberId, it, askers) } ?: askers
        val asked = waiting.filter { it.second in picked }
        val named = if (command.title == null) asked else matchByTitle(command.title, asked) { it.first.question }
        return named.map { (question, asker) -> question.toTarget(asker.shortName()) }
    }

    /** 받은 질문과 물어본 사람. 다른 사람의 글이라 연결이 끊겼거나 둘 중 하나가 동의를 철회했으면 AI가 다루지 않는다. */
    private fun findAnswerable(memberId: Long): List<Pair<ParentQuestionResDto, ConnectionResDto>> {
        if (hasWithdrawn(memberId)) return emptyList()
        val askers =
            people
                .connections(memberId)
                .filter { it.relationType == RelationType.PARENT && !hasWithdrawn(it.counterpartMemberId) }
                .associateBy { it.counterpartMemberId }
        return parentQuestionService.listReceived(memberId).mapNotNull { question ->
            askers[question.askerMemberId]?.let { question to it }
        }
    }

    private fun hasWithdrawn(memberId: Long) = consentService.hasWithdrawn(memberId, ConsentType.FAMILY_CONNECT)

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ): ActionTarget? {
        val id = target.question?.id
        return parentQuestionService.listSent(memberId).find { it.id == id }?.toTarget(asker = null)
            ?: findAnswerable(memberId).find { it.first.id == id }?.let { (question, asker) -> question.toTarget(asker.shortName()) }
    }

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val question = target?.question
        if (question == null) {
            val body = command.body ?: throw ActionStop(ActionStatus.INVALID, "무엇을 물어볼지 알려 주세요.")
            val reqDto = validator.requireValid(AskParentReqDto(findParent(memberId, command).counterpartMemberId, body))
            return { ActionStep(after = parentQuestionService.ask(memberId, reqDto).toTarget(asker = null)) }
        }
        val body = command.body ?: throw ActionStop(ActionStatus.INVALID, "뭐라고 답할지 알려 주세요.")
        // 답을 가족 지식에 넣는 것은 따로 동의할 일이라 말로 하지 않는다.
        val reqDto = validator.requireValid(AnswerParentQuestionReqDto(body, addToFamilyKnowledge = false))
        return { ActionStep(target, parentQuestionService.answer(memberId, question.id, reqDto).toTarget(question.asker)) }
    }

    override fun audience(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): ActionAudience {
        val receiver =
            if (target == null) {
                findParent(memberId, command)
            } else {
                findAnswerable(memberId).find { it.first.id == target.question?.id }?.second
                    ?: throw ActionStop(ActionStatus.NOT_ALLOWED, "지금은 답할 수 없는 질문이에요.")
            }
        return listOf(receiver).let { it.toAudience(it.names(quote = "'")) }
    }

    private fun findParent(
        memberId: Long,
        command: ParsedCommand,
    ): ConnectionResDto {
        val parents = people.connections(memberId).filter { it.isCounterpartParent() }
        if (parents.isEmpty()) throw ActionStop(ActionStatus.NOT_ALLOWED, "연결된 부모님이 없어서 질문을 보낼 수 없어요.")
        return people.requireOne(memberId, command.person, parents)
    }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) = parentQuestionService.delete(memberId, requireNotNull(step.after?.question).id)
}
