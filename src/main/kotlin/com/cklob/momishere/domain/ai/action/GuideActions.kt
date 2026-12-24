package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.knowhow.guide.CreateGuideReqDto
import com.cklob.momishere.domain.knowhow.guide.GuideResDto
import com.cklob.momishere.domain.knowhow.guide.GuideService
import jakarta.validation.Validator
import org.springframework.stereotype.Component
import java.time.Instant

/** 생활 가이드. 만들기는 AI가 수십 초 걸려 시작만 기록하고 [GuideActionWorker]가 뒤에서 만든다. */
@Component
class GuideActions(
    private val guideService: GuideService,
    private val validator: Validator,
) : ActionHandler {
    override val type = ActionTargetType.GUIDE

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val guides = guideService.listGuides(memberId).map { it.toTarget() }
        return if (command.title == null) guides else matchByTitle(command.title, guides) { it.name() }
    }

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ) = target.guide?.let { guideService.findGuide(memberId, it.id) }?.toTarget()

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val guide = target?.guide
        if (guide == null) {
            validator.requireValid(CreateGuideReqDto(question = command.requireTitle()))
            return { ActionStep() }
        }
        return {
            guideService.deleteGuide(memberId, guide.id)
            ActionStep(before = target)
        }
    }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) {
        step.before?.guide?.let { guideService.restoreGuide(memberId, it) }
        step.after?.guide?.let { guideService.deleteGuide(memberId, it.id) }
    }
}

/** 생활 가이드의 준비물, 단계, 마무리 확인 항목. `title`은 가이드 이름이고 `body`가 항목이다. */
@Component
class GuideItemActions(
    private val guideService: GuideService,
) : ActionHandler {
    override val type = ActionTargetType.GUIDE_ITEM

    override fun nameOf(command: ParsedCommand) = command.body

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val guides = guideService.listGuides(memberId)
        val named = if (command.title == null) guides else matchByTitle(command.title, guides) { it.title }
        val items = named.flatMap { it.toItems() }.filter { it.guideItem?.checked == false }
        return if (command.body == null) items else matchByTitle(command.body, items) { it.name() }
    }

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ) = target.guideItem?.let { item ->
        guideService.findGuide(memberId, item.guideId)?.toItems()?.find { it.guideItem?.itemId == item.itemId }
    }

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val item = requireNotNull(target?.guideItem)
        return {
            guideService.setItemChecked(memberId, item.guideId, item.itemId, true)
            ActionStep(target, ActionTarget(guideItem = item.copy(checked = true)))
        }
    }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) {
        val item = requireNotNull(step.before?.guideItem)
        guideService.setItemChecked(memberId, item.guideId, item.itemId, item.checked)
    }

    private fun GuideResDto.toItems(): List<ActionTarget> =
        (supplies + steps + checklist).map { ActionTarget(guideItem = ActionGuideItem(id, title, it.id, it.content, it.checked)) }
}
