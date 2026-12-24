package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.consent.ConsentService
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
    private val consentService: ConsentService,
    private val cloneService: CloneService,
    private val transactionTemplate: TransactionTemplate,
) : FamilyRecipeService {
    @Transactional(propagation = Propagation.SUPPORTS)
    override fun register(
        memberId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto =
        transactionTemplate.saveThenPush(notificationService) {
            val saved = save(memberId, reqDto)
            saved to requestApproval(memberId, saved, ::recipeRequestedMessage)
        }

    @Transactional(propagation = Propagation.SUPPORTS)
    override fun update(
        memberId: Long,
        recipeId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto =
        transactionTemplate.saveThenPush(notificationService) {
            val recipe = findOwnedLocked(memberId, recipeId)
            if (recipe.kind != reqDto.kind) throw ExpectedException("kind는 바꿀 수 없습니다.", HttpStatus.BAD_REQUEST)
            requireValidContent(reqDto)
            val before = toResDtos(listOf(recipe)).single()
            val wasPending = recipe.status == ApprovalStatus.PENDING
            recipe.title = reqDto.title.trim()
            recipe.body = reqDto.body.trim()
            recipe.cookMinutes = reqDto.cookMinutes
            familyRecipeIngredientRepository.deleteAllByRecipeId(recipeId)
            familyRecipeStepRepository.deleteAllByRecipeId(recipeId)
            val after = saveContent(recipe, reqDto)
            if (after == before) {
                after to emptyList()
            } else {
                // 가족이 승인한 것은 고치기 전 내용이다. 다시 승인받을 때까지 추천과 AI 답변에 쓰지 않는다.
                dropFromIndex(recipe)
                recipe.status = ApprovalStatus.PENDING
                recipe.reviewedByMemberId = null
                recipe.reviewedAt = null
                recipe.version += 1
                val updated = after.copy(status = recipe.status, reviewedByMemberId = null, version = recipe.version)
                // 이미 승인을 기다리던 글은 등록할 때 알렸다
                updated to (if (wasPending) emptyList() else requestApproval(memberId, updated, ::recipeEditedMessage))
            }
        }

    @Transactional
    override fun delete(
        memberId: Long,
        recipeId: Long,
    ) {
        val recipe = findOwnedLocked(memberId, recipeId)
        dropFromIndex(recipe)
        // 재료와 단계는 ON DELETE CASCADE로 함께 지워진다
        familyRecipeRepository.delete(recipe)
    }

    /** 앱에는 레시피 승인 화면만 있다. 팁은 승인할 곳이 없어 알리지 않는다. */
    private fun requestApproval(
        memberId: Long,
        recipe: FamilyRecipeResDto,
        message: (MemberLanguage, String?, String) -> String,
    ): List<PushMessage> {
        if (recipe.kind != FamilyRecipeKind.RECIPE) return emptyList()
        val authorName = memberService.findDisplayName(memberId)
        return familyConnections(memberId).mapNotNull { receiver ->
            notify(receiver.counterpartMemberId) { message(it, authorName, recipe.title) }
        }
    }

    /** 색인에 올라가 있으면 삭제 작업을 남긴다 (ADR 0017). */
    private fun dropFromIndex(recipe: FamilyRecipe) {
        val familyId = recipe.indexFamilyId ?: return
        recipe.indexFamilyId = null
        indexService.enqueueItem(familyId, requireNotNull(recipe.id))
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
        requireValidContent(reqDto)
        val recipe =
            familyRecipeRepository.save(
                FamilyRecipe(
                    authorMemberId = memberId,
                    kind = reqDto.kind,
                    title = reqDto.title.trim(),
                    body = reqDto.body.trim(),
                    cookMinutes = reqDto.cookMinutes,
                ),
            )
        return saveContent(recipe, reqDto)
    }

    private fun requireValidContent(reqDto: CreateFamilyRecipeReqDto) {
        invalidContentReason(reqDto.kind, reqDto.body, reqDto.ingredients.size, reqDto.steps.size)?.let {
            throw ExpectedException(it, HttpStatus.BAD_REQUEST)
        }
    }

    private fun saveContent(
        recipe: FamilyRecipe,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto {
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
            throw notFound()
        }
        return toResDtos(listOf(recipe)).single()
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun approve(
        memberId: Long,
        recipeId: Long,
        version: Int?,
    ): FamilyRecipeResDto =
        transactionTemplate.saveThenPush(notificationService) {
            review(memberId, recipeId, version, ApprovalStatus.APPROVED)
        }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun reject(
        memberId: Long,
        recipeId: Long,
        version: Int?,
    ): FamilyRecipeResDto =
        transactionTemplate.saveThenPush(notificationService) {
            review(memberId, recipeId, version, ApprovalStatus.REJECTED)
        }

    override fun findTitlesForAi(memberId: Long): List<String> =
        findUsableByAi(memberId).filter { it.kind == FamilyRecipeKind.RECIPE }.map { it.title }

    override fun findForAi(
        memberId: Long,
        titles: Collection<String>,
    ): List<FamilyRecipeResDto> = toResDtos(findUsableByAi(memberId).filter { it.kind == FamilyRecipeKind.RECIPE && it.title in titles })

    override fun findUsableIdsForAi(
        memberId: Long,
        ids: Collection<Long>,
    ): Set<Long> {
        if (ids.isEmpty()) return emptySet()
        val family = familyForAi(memberId)
        return familyRecipeRepository
            .findAllById(ids.toSet())
            .filter { (it.authorMemberId in family || it.indexFamilyId in family) && isUsableByAi(it, consentService) }
            .map { requireNotNull(it.id) }
            .toSet()
    }

    override fun findApprovedFor(reqDto: FindApprovedFamilyRecipesReqDto): List<FamilyRecipeResDto> =
        rankByIngredientMatch(toResDtos(findUsableByAi(reqDto.memberId)), reqDto.ingredients).take(reqDto.limit)

    private fun findUsableByAi(memberId: Long): List<FamilyRecipe> =
        familyRecipeRepository
            .findAllByAuthorMemberIdInAndStatusOrderByIdDesc(familyForAi(memberId), ApprovalStatus.APPROVED)
            .filter { isUsableByAi(it, consentService) }

    private fun review(
        memberId: Long,
        recipeId: Long,
        version: Int?,
        decision: ApprovalStatus,
    ): Pair<FamilyRecipeResDto, List<PushMessage>> {
        val recipe = familyRecipeRepository.findLockedById(recipeId) ?: throw notFound()
        val connections = familyConnections(memberId)
        requireReviewable(memberId, recipe.authorMemberId, connections.map { it.counterpartMemberId }, recipe.status)
        // 버전을 보내지 않는 앱은 고치지 않은 레시피(버전 1)만 처리할 수 있다. 고친 레시피를 못 본 채 승인하는 일을 막는다.
        if ((version ?: 1) != recipe.version) {
            throw ExpectedException("그사이 레시피가 바뀌었습니다. 내용을 다시 확인해 주세요.", HttpStatus.CONFLICT)
        }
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

    override fun findAudience(memberId: Long): List<ConnectionResDto> = familyConnections(memberId)

    /** 친구에게는 가족 레시피를 보여주지 않는다. 친구 초대 화면이 그렇게 약속한다. */
    private fun familyConnections(memberId: Long): List<ConnectionResDto> =
        connectService.listConnections(memberId).filter { it.relationType != RelationType.FRIEND }

    private fun familyOf(memberId: Long): List<Long> = familyConnections(memberId).map { it.counterpartMemberId } + memberId

    /** 클론을 끈 부모의 글은 AI에 쓰지 않는다. */
    private fun familyForAi(memberId: Long): List<Long> = familyOf(memberId) - cloneService.findPausedParentIds(memberId)

    private fun findById(recipeId: Long): FamilyRecipe = familyRecipeRepository.findById(recipeId).orElseThrow { notFound() }

    private fun findOwnedLocked(
        memberId: Long,
        recipeId: Long,
    ): FamilyRecipe = familyRecipeRepository.findLockedById(recipeId)?.takeIf { it.authorMemberId == memberId } ?: throw notFound()

    private fun notFound() = ExpectedException("존재하지 않는 레시피입니다.", HttpStatus.NOT_FOUND)

    private fun toResDtos(recipes: List<FamilyRecipe>): List<FamilyRecipeResDto> {
        if (recipes.isEmpty()) return emptyList()
        val ids = recipes.map { requireNotNull(it.id) }
        val ingredients = familyRecipeIngredientRepository.findAllByRecipeIdInOrderByIdAsc(ids).groupBy { it.recipeId }
        val steps = familyRecipeStepRepository.findAllByRecipeIdInOrderByStepOrderAsc(ids).groupBy { it.recipeId }
        return recipes.map { it.toResDto(ingredients[it.id].orEmpty(), steps[it.id].orEmpty()) }
    }
}
