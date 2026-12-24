package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.shopping.CreateOwnedItemReqDto
import com.cklob.momishere.domain.shopping.CreateShoppingItemReqDto
import com.cklob.momishere.domain.shopping.ShoppingService
import com.cklob.momishere.domain.shopping.UpdateShoppingItemReqDto
import jakarta.validation.Validator
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class ShoppingActions(
    private val shoppingService: ShoppingService,
    private val validator: Validator,
) : ActionHandler {
    override val type = ActionTargetType.SHOPPING

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val items = shoppingService.listItems(memberId).filterNot { it.checked }.map { it.toTarget() }
        return if (command.title == null) items else matchByTitle(command.title, items) { it.name() }
    }

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ) = shoppingService.listItems(memberId).find { it.id == target.shopping?.id }?.toTarget()

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val item = target?.shopping
        return when {
            item == null -> {
                val reqDto = validator.requireValid(CreateShoppingItemReqDto(name = command.requireTitle(), quantity = command.quantity))
                ({ ActionStep(after = shoppingService.addItem(memberId, reqDto).toTarget()) })
            }
            kind == ActionKind.UPDATE_SHOPPING -> {
                if (command.newTitle == null && command.quantity == null) throw nothingToChange()
                val reqDto =
                    validator.requireValid(UpdateShoppingItemReqDto(command.newTitle ?: item.name, command.quantity ?: item.quantity))
                ({ ActionStep(target, shoppingService.updateItem(memberId, item.id, reqDto).toTarget()) })
            }
            kind == ActionKind.CHECK_SHOPPING -> ({ ActionStep(target, shoppingService.setChecked(memberId, item.id, true).toTarget()) })
            else -> (
                {
                    shoppingService.deleteItem(memberId, item.id)
                    ActionStep(before = target)
                }
            )
        }
    }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) {
        val before = step.before?.shopping
        val after = step.after?.shopping
        when {
            before == null -> shoppingService.deleteItem(memberId, requireNotNull(after).id)
            after == null -> shoppingService.restoreItem(memberId, before)
            before.checked != after.checked -> shoppingService.setChecked(memberId, after.id, before.checked)
            else -> shoppingService.updateItem(memberId, after.id, UpdateShoppingItemReqDto(before.name, before.quantity))
        }
    }
}

@Component
class PantryActions(
    private val shoppingService: ShoppingService,
    private val validator: Validator,
) : ActionHandler {
    override val type = ActionTargetType.PANTRY

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val items = shoppingService.listOwnedItems(memberId).map { it.toTarget() }
        return if (command.title == null) items else matchByTitle(command.title, items) { it.name() }
    }

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ) = shoppingService.listOwnedItems(memberId).find { it.id == target.pantry?.id }?.toTarget()

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val item = target?.pantry
        if (item != null && kind == ActionKind.UPDATE_PANTRY) {
            if (command.newTitle == null && command.quantity == null) throw nothingToChange()
            val reqDto = validator.requireValid(CreateOwnedItemReqDto(command.newTitle ?: item.name, quantity = command.quantity))
            return { ActionStep(target, shoppingService.updateOwnedItem(memberId, item.id, reqDto).toTarget()) }
        }
        if (item != null) {
            return {
                shoppingService.deleteOwnedItem(memberId, item.id)
                ActionStep(before = target)
            }
        }
        val reqDto = validator.requireValid(CreateOwnedItemReqDto(name = command.requireTitle(), quantity = command.quantity))
        return {
            // 같은 이름이 있으면 서비스가 그 물건을 고친다. 되돌릴 때 지우지 않게 전의 값을 남긴다.
            val before = shoppingService.listOwnedItems(memberId)
            val added = shoppingService.addOwnedItem(memberId, reqDto)
            ActionStep(before = before.find { it.id == added.id }?.toTarget(), after = added.toTarget())
        }
    }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) {
        val before = step.before?.pantry
        if (before == null) {
            shoppingService.deleteOwnedItem(memberId, requireNotNull(step.after?.pantry).id)
        } else {
            shoppingService.restoreOwnedItem(memberId, before)
        }
    }
}
