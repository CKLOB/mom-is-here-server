package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.saveFamilyNotice
import com.cklob.momishere.domain.notification.saveThenPush
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

@Service
@Transactional(readOnly = true)
class FamilyRecipeServiceImpl(
    private val familyRecipeRepository: FamilyRecipeRepository,
    private val familyRecipeIngredientRepository: FamilyRecipeIngredientRepository,
    private val familyRecipeStepRepository: FamilyRecipeStepRepository,
    private val connectService: ConnectService,
    private val indexService: FamilyKnowledgeIndexService,
    private val notificationService: NotificationService,
    private val memberService: MemberService,
    private val transactionTemplate: TransactionTemplate,
) : FamilyRecipeService {
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun register(
        memberId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto =
        transactionTemplate.saveThenPush(notificationService) {
            val saved = save(memberId, reqDto)
            // 앱에는 레시피 승인 화면만 있다. 팁은 승인할 곳이 없어 알리지 않는다
            val receivers = if (reqDto.kind == FamilyRecipeKind.RECIPE) familyConnections(memberId) else emptyList()
            val authorName = memberService.findDisplayName(memberId)
            saved to
                receivers.mapNotNull { receiver ->
                    notify(receiver.counterpartMemberId) { recipeRequestedMessage(it, authorName, saved.title) }
                }
        }

    @Transactional
    override fun registerAnswerTip(
        parentMemberId: Long,
        childMemberId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto {
        val recipe = findById(save(parentMemberId, reqDto).id)
        applyReview(recipe, childMemberId, ApprovalStatus.APPROVED, parentMemberId)
        return toResDtos(listOf(recipe)).single()
    }

    private fun save(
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

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun approve(
        memberId: Long,
        recipeId: Long,
    ): FamilyRecipeResDto = transactionTemplate.saveThenPush(notificationService) { review(memberId, recipeId, ApprovalStatus.APPROVED) }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun reject(
        memberId: Long,
        recipeId: Long,
    ): FamilyRecipeResDto = transactionTemplate.saveThenPush(notificationService) { review(memberId, recipeId, ApprovalStatus.REJECTED) }

    override fun findApprovedFor(reqDto: FindApprovedFamilyRecipesReqDto): List<FamilyRecipeResDto> {
        val approved =
            familyRecipeRepository.findAllByAuthorMemberIdInAndStatusOrderByIdDesc(familyOf(reqDto.memberId), ApprovalStatus.APPROVED)
        return rankByIngredientMatch(toResDtos(approved), reqDto.ingredients).take(reqDto.limit)
    }

    private fun review(
        memberId: Long,
        recipeId: Long,
        decision: ApprovalStatus,
    ): Pair<FamilyRecipeResDto, List<PushMessage>> {
        val recipe = findById(recipeId)
        val connections = familyConnections(memberId)
        requireReviewable(memberId, recipe.authorMemberId, connections.map { it.counterpartMemberId }, recipe.status)
        val parentMemberId = connections.first { it.counterpartMemberId == recipe.authorMemberId }.parentMemberId
        applyReview(recipe, memberId, decision, parentMemberId)
        val push =
            if (recipe.kind == FamilyRecipeKind.RECIPE) {
                notify(recipe.authorMemberId) { recipeReviewedMessage(it, recipe.title, decision == ApprovalStatus.APPROVED) }
            } else {
                null
            }
        return toResDtos(listOf(recipe)).single() to listOfNotNull(push)
    }

    private fun applyReview(
        recipe: FamilyRecipe,
        reviewerId: Long,
        decision: ApprovalStatus,
        parentMemberId: Long?,
    ) {
        recipe.status = decision
        recipe.reviewedByMemberId = reviewerId
        recipe.reviewedAt = Instant.now()
        // AI 가족 지식 색인: 승인하면 올리고 반려하면 뺀다 (ADR 0017). 실제 전송은 FamilyKnowledgeIndexWorker가 한다.
        val familyId = indexFamilyIdOf(parentMemberId)
        recipe.indexFamilyId = if (decision == ApprovalStatus.APPROVED) familyId else null
        if (familyId != null) indexService.enqueueItem(familyId, requireNotNull(recipe.id))
    }

    private fun notify(
        receiverId: Long,
        body: (MemberLanguage) -> String,
    ): PushMessage? {
        val language = memberService.findLanguage(receiverId)
        return notificationService.saveFamilyNotice(receiverId, language, body(language), deepLink = "/knowhow/recipes")
    }

    /** 친구에게는 가족 레시피를 보여주지 않는다. 친구 초대 화면이 그렇게 약속한다. */
    private fun familyConnections(memberId: Long): List<ConnectionResDto> =
        connectService.listConnections(memberId).filter { it.relationType != RelationType.FRIEND }

    private fun familyOf(memberId: Long): List<Long> = familyConnections(memberId).map { it.counterpartMemberId } + memberId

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
