package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.context.toLifeText
import com.cklob.momishere.domain.knowhow.family.CreateFamilyRecipeReqDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeResDto
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.knowhow.family.QueryFamilyRecipeReqDto
import com.cklob.momishere.domain.knowhow.family.invalidContentReason
import jakarta.validation.Validator
import org.springframework.stereotype.Component
import java.time.Instant

private const val MAX_STEP_LENGTH = 500
private const val MAX_FAMILY_NAMES = 3
private const val MAX_FAMILY_NAME_LENGTH = 10

/** 가족과 나누는 레시피와 팁. */
@Component
class FamilyRecipeActions(
    private val familyRecipeService: FamilyRecipeService,
    private val validator: Validator,
) : ActionHandler {
    override val type = ActionTargetType.FAMILY_RECIPE

    override fun find(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
    ): List<ActionTarget> {
        val mine = findMine(memberId)
        return if (command.title == null) mine else matchByTitle(command.title, mine) { it.name() }
    }

    override fun findCurrent(
        memberId: Long,
        target: ActionTarget,
    ) = findMine(memberId).find { it.familyRecipe?.id == target.familyRecipe?.id }

    private fun findMine(memberId: Long): List<ActionTarget> =
        familyRecipeService.query(memberId, QueryFamilyRecipeReqDto()).filter { it.authorMemberId == memberId }.map { it.toTarget() }

    override fun prepare(
        memberId: Long,
        kind: ActionKind,
        command: ParsedCommand,
        target: ActionTarget?,
    ): () -> ActionStep {
        val recipe = target?.familyRecipe
        return when {
            recipe == null -> {
                val reqDto = toCreate(command)
                ({ ActionStep(after = familyRecipeService.register(memberId, reqDto).toTarget()) })
            }
            kind == ActionKind.UPDATE_FAMILY_RECIPE -> {
                val reqDto = toUpdate(recipe, command)
                ({ ActionStep(target, familyRecipeService.update(memberId, recipe.id, reqDto).toTarget()) })
            }
            else -> (
                {
                    familyRecipeService.delete(memberId, recipe.id)
                    ActionStep(before = target)
                }
            )
        }
    }

    private fun toCreate(command: ParsedCommand): CreateFamilyRecipeReqDto {
        val title = command.requireTitle()
        if (command.body == null && command.ingredients == null && command.steps == null) {
            throw ActionStop(ActionStatus.INVALID, "레시피면 재료와 만드는 순서를, 팁이면 내용을 알려 주세요.")
        }
        return validated(
            CreateFamilyRecipeReqDto(
                kind = command.recipeKind(),
                title = title,
                body = command.body.orEmpty(),
                ingredients = command.ingredients.orEmpty(),
                steps = command.steps.orEmpty(),
            ),
        )
    }

    private fun toUpdate(
        recipe: FamilyRecipeResDto,
        command: ParsedCommand,
    ): CreateFamilyRecipeReqDto {
        if (listOf(command.newTitle, command.body, command.ingredients, command.steps).all { it == null }) {
            throw ActionStop(ActionStatus.INVALID, "무엇을 어떻게 바꿀지 알려 주세요.")
        }
        return validated(
            CreateFamilyRecipeReqDto(
                kind = recipe.kind,
                title = command.newTitle ?: recipe.title,
                body = command.body ?: recipe.body,
                ingredients = command.ingredients ?: recipe.ingredients,
                steps = command.steps ?: recipe.steps,
                cookMinutes = recipe.cookMinutes,
            ),
        )
    }

    /** 저장할 때 거절될 글은 올릴지 묻지도 않게 미리 확인한다. */
    private fun validated(reqDto: CreateFamilyRecipeReqDto): CreateFamilyRecipeReqDto {
        validator.requireValid(reqDto)
        // 목록 안의 값에 붙인 제약은 컴파일한 결과에 남지 않아 위에서 걸리지 않는다.
        reqDto.ingredients.forEach(validator::requireValid)
        if (reqDto.steps.any { it.length > MAX_STEP_LENGTH }) {
            throw ActionStop(ActionStatus.INVALID, "조리 단계는 ${MAX_STEP_LENGTH}자 이하여야 합니다.")
        }
        invalidContentReason(reqDto.kind, reqDto.body, reqDto.ingredients.size, reqDto.steps.size)?.let {
            throw ActionStop(ActionStatus.INVALID, it)
        }
        return reqDto
    }

    override fun audience(
        memberId: Long,
        kind: ActionKind,
    ): String? {
        if (kind.isDelete()) return null
        val family = familyRecipeService.findAudience(memberId)
        if (family.isEmpty()) return "지금은 연결된 가족이 없어 나만 봐요."
        val names =
            family.take(MAX_FAMILY_NAMES).joinToString {
                it.displayName?.let { name -> toLifeText(name, MAX_FAMILY_NAME_LENGTH) } ?: "이름 없는 가족"
            }
        val rest = if (family.size > MAX_FAMILY_NAMES) " 외 ${family.size - MAX_FAMILY_NAMES}명" else ""
        return "연결된 가족도 볼 수 있어요: $names$rest."
    }

    override fun revert(
        memberId: Long,
        step: ActionStep,
        executedAt: Instant,
    ) = familyRecipeService.delete(memberId, requireNotNull(step.after?.familyRecipe).id)
}
