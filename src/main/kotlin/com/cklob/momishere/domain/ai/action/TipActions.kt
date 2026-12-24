package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.knowhow.tip.CreateTipCommand
import com.cklob.momishere.domain.knowhow.tip.CreateTipReqDto
import com.cklob.momishere.domain.knowhow.tip.PageReqDto
import com.cklob.momishere.domain.knowhow.tip.QueryMyTipCommand
import com.cklob.momishere.domain.knowhow.tip.QuerySavedTipCommand
import com.cklob.momishere.domain.knowhow.tip.TipMemberReqDto
import com.cklob.momishere.domain.knowhow.tip.TipResDto
import com.cklob.momishere.domain.knowhow.tip.TipService
import com.cklob.momishere.domain.knowhow.tip.UpdateTipCommand
import com.cklob.momishere.domain.knowhow.tip.requireNoPersonalData
import jakarta.validation.Validator
import org.springframework.stereotype.Component
import java.time.Instant

// ponytail: 내가 쓰거나 저장한 노하우를 최근 1000개까지 읽어 이름을 견준다. 더 많아지면 제목으로 찾는 쿼리를 만든다.
private val EVERY_TIP = PageReqDto(size = 1000)

/** 공개하는 노하우와 노하우 저장. */
@Component
class TipActions(
    private val tipService: TipService,
    private val validator: Validator,
) : ActionHandler {
    override val type = ActionTargetType.TIP

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val tips =
            when (kind) {
                ActionKind.SAVE_TIP -> {
                    val savedIds = findSaved(memberId).map { it.tip?.id }.toSet()
                    tipService.findPublicByTitle(command.requireTitle()).map { it.toTarget(saved = it.id in savedIds) }
                }
                ActionKind.UNSAVE_TIP -> findSaved(memberId)
                else -> findMine(memberId)
            }
        return if (command.title == null) tips else matchByTitle(command.title, tips) { it.name() }
    }

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ): ActionTarget? {
        val tip = target.tip ?: return null
        if (tip.saved == null) return findMine(memberId).find { it.tip?.id == tip.id }
        val saved = findSaved(memberId).find { it.tip?.id == tip.id }
        return saved ?: tipService.findPublicTip(tip.id)?.toTarget(saved = false)
    }

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val tip = target?.tip
        if (tip == null) {
            val body = command.body ?: throw ActionStop(ActionStatus.INVALID, "올릴 내용을 알려 주세요.")
            val reqDto = validated(CreateTipReqDto(command.requireTitle(), body))
            return { ActionStep(after = tipService.create(CreateTipCommand(memberId, reqDto)).toMine()) }
        }
        val reqDto = TipMemberReqDto(tip.id, memberId)
        return when (kind) {
            ActionKind.UPDATE_TIP -> prepareUpdate(memberId, tip, command, target)
            ActionKind.SAVE_TIP -> {
                if (tip.saved == true) throw ActionStop(ActionStatus.NOT_ALLOWED, "'${tip.title}' 노하우는 이미 저장했어요.")
                ({ setSaved(reqDto, target, true) })
            }
            ActionKind.UNSAVE_TIP -> ({ setSaved(reqDto, target, false) })
            else -> (
                {
                    tipService.delete(reqDto)
                    ActionStep(before = target)
                }
            )
        }
    }

    private fun prepareUpdate(
        memberId: Long,
        tip: ActionTip,
        command: ParsedCommand,
        target: ActionTarget,
    ): () -> ActionStep {
        if (command.newTitle == null && command.body == null) {
            throw nothingToChange()
        }
        val reqDto = validated(CreateTipReqDto(command.newTitle ?: tip.title, command.body ?: tip.body.orEmpty(), tip.source))
        return { ActionStep(target, tipService.update(UpdateTipCommand(tip.id, memberId, reqDto)).toMine()) }
    }

    /** 저장할 때 거절될 글은 올릴지 묻지도 않게 미리 확인한다. */
    private fun validated(reqDto: CreateTipReqDto): CreateTipReqDto = validator.requireValid(reqDto).also(::requireNoPersonalData)

    private fun setSaved(
        reqDto: TipMemberReqDto,
        before: ActionTarget,
        saved: Boolean,
    ): ActionStep {
        if (saved) tipService.save(reqDto) else tipService.unsave(reqDto)
        return ActionStep(before, ActionTarget(tip = before.tip?.copy(saved = saved)))
    }

    override fun audience(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ) = ActionAudience("검토를 거쳐 모든 사용자에게 공개돼요.").takeIf { kind == ActionKind.ADD_TIP || kind == ActionKind.UPDATE_TIP }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) {
        val reqDto = TipMemberReqDto(requireNotNull(step.after?.tip).id, memberId)
        when (step.before?.tip?.saved) {
            null -> tipService.delete(reqDto)
            true -> tipService.save(reqDto)
            false -> tipService.unsave(reqDto)
        }
    }

    private fun findMine(memberId: Long): List<ActionTarget> =
        tipService.queryMine(QueryMyTipCommand(memberId, EVERY_TIP)).content.map {
            ActionTarget(tip = ActionTip(it.id, it.title, it.body, it.source))
        }

    private fun findSaved(memberId: Long): List<ActionTarget> =
        tipService.querySaved(QuerySavedTipCommand(memberId, EVERY_TIP)).content.map { it.toTarget(saved = true) }

    private fun TipResDto.toMine() = ActionTarget(tip = ActionTip(id, title, body, source))

    private fun TipResDto.toTarget(saved: Boolean) = ActionTarget(tip = ActionTip(id, title, saved = saved))
}
