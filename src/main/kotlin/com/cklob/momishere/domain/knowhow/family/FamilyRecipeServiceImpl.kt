package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
@Transactional(readOnly = true)
class FamilyRecipeServiceImpl(
    private val familyRecipeRepository: FamilyRecipeRepository,
    private val familyRecipeIngredientRepository: FamilyRecipeIngredientRepository,
    private val familyRecipeStepRepository: FamilyRecipeStepRepository,
    private val connectService: ConnectService,
    private val indexService: FamilyKnowledgeIndexService,
) : FamilyRecipeService {
    @Transactional
    override fun register(
        memberId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto {
        invalidContentReason(reqDto.kind, reqDto.body, reqDto.ingredients.size, reqDto.steps.size)?.let {
            throw ExpectedException(it, HttpStatus.BAD_REQUEST)
        }
        val recipe =
            familyRecipeRepository.save(
                FamilyRecipe(authorMemberId = memberId, kind = reqDto.kind, title = reqDto.title.trim(), body = reqDto.body.trim()),
            )
        val recipeId = requireNotNull(recipe.id)
        val ingredients =
            familyRecipeIngredientRepository.saveAll(
                reqDto.ingredients.map {
                    FamilyRecipeIngredient(
                        recipeId = recipeId,
                        name = it.name.trim(),
                        quantity = it.quantity?.trim(),
                    )
                },
            )
        val steps =
            familyRecipeStepRepository.saveAll(
                reqDto.steps.mapIndexed {
                    i,
                    content,
                    ->
                    FamilyRecipeStep(recipeId = recipeId, stepOrder = i + 1, content = content.trim())
                },
            )
        return recipe.toResDto(ingredients, steps)
    }

    // ponytail: 본인과 연결된 가족의 글을 모두 읽어 메모리에서 거른다. 가족 단위라 적다. 많아지면 Specification과 페이지로 바꾼다.
    override fun query(
        memberId: Long,
        reqDto: QueryFamilyRecipeReqDto,
    ): List<FamilyRecipeResDto> {
        val recipes =
            familyRecipeRepository
                .findAllByAuthorMemberIdInOrderByIdDesc(familyOf(memberId))
                .filter { (reqDto.kind == null || it.kind == reqDto.kind) && (reqDto.status == null || it.status == reqDto.status) }
        return toResDtos(recipes).filter { matchesKeyword(it, reqDto.keyword) }
    }

    override fun get(
        memberId: Long,
        recipeId: Long,
    ): FamilyRecipeResDto {
        val recipe = findById(recipeId)
        if (recipe.authorMemberId !in familyOf(memberId)) {
            throw ExpectedException("존재하지 않는 레시피입니다.", HttpStatus.NOT_FOUND)
        }
        return toResDtos(listOf(recipe)).single()
    }

    @Transactional
    override fun approve(
        memberId: Long,
        recipeId: Long,
    ): FamilyRecipeResDto = review(memberId, recipeId, ApprovalStatus.APPROVED)

    @Transactional
    override fun reject(
        memberId: Long,
        recipeId: Long,
    ): FamilyRecipeResDto = review(memberId, recipeId, ApprovalStatus.REJECTED)

    override fun findApprovedFor(reqDto: FindApprovedFamilyRecipesReqDto): List<FamilyRecipeResDto> {
        val approved =
            familyRecipeRepository.findAllByAuthorMemberIdInAndStatusOrderByIdDesc(familyOf(reqDto.memberId), ApprovalStatus.APPROVED)
        return rankByIngredientMatch(toResDtos(approved), reqDto.ingredients).take(reqDto.limit)
    }

    private fun review(
        memberId: Long,
        recipeId: Long,
        decision: ApprovalStatus,
    ): FamilyRecipeResDto {
        val recipe = findById(recipeId)
        val connections = connectService.listConnections(memberId)
        requireReviewable(memberId, recipe.authorMemberId, connections.map { it.counterpartMemberId }, recipe.status)
        recipe.status = decision
        recipe.reviewedByMemberId = memberId
        recipe.reviewedAt = Instant.now()
        // AI 가족 지식 색인: 승인하면 올리고 반려하면 뺀다 (ADR 0017). 실제 전송은 FamilyKnowledgeIndexWorker가 한다.
        val parentMemberId = connections.first { it.counterpartMemberId == recipe.authorMemberId }.parentMemberId
        val familyId = indexFamilyIdOf(parentMemberId)
        recipe.indexFamilyId = if (decision == ApprovalStatus.APPROVED) familyId else null
        if (familyId != null) indexService.enqueueItem(familyId, requireNotNull(recipe.id))
        return toResDtos(listOf(recipe)).single()
    }

    private fun connectedIds(memberId: Long): List<Long> = connectService.listConnections(memberId).map { it.counterpartMemberId }

    private fun familyOf(memberId: Long): List<Long> = connectedIds(memberId) + memberId

    private fun findById(recipeId: Long): FamilyRecipe =
        familyRecipeRepository.findById(recipeId).orElseThrow {
            ExpectedException("존재하지 않는 레시피입니다.", HttpStatus.NOT_FOUND)
        }

    private fun toResDtos(recipes: List<FamilyRecipe>): List<FamilyRecipeResDto> {
        if (recipes.isEmpty()) return emptyList()
        val ids = recipes.map { requireNotNull(it.id) }
        val ingredients = familyRecipeIngredientRepository.findAllByRecipeIdInOrderByIdAsc(ids).groupBy { it.recipeId }
        val steps = familyRecipeStepRepository.findAllByRecipeIdInOrderByStepOrderAsc(ids).groupBy { it.recipeId }
        return recipes.map { it.toResDto(ingredients[it.id].orEmpty(), steps[it.id].orEmpty()) }
    }
}
