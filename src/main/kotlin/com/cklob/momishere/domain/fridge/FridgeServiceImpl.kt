package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.knowhow.family.FindApprovedFamilyRecipesReqDto
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.RecipeResponse
import com.cklob.momishere.global.ai.withLanguage
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.exception.requireTexts
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

// AI 서비스 familyRecipes 최대 개수
private const val FAMILY_RECIPE_LIMIT = 20
private const val MAX_INGREDIENT_NAME_LENGTH = 100
private const val MAX_EXCLUDE_TITLE_LENGTH = 200

@Service
@Transactional(readOnly = true)
class FridgeServiceImpl(
    private val fridgeScanRepository: FridgeScanRepository,
    private val fridgeScanIngredientRepository: FridgeScanIngredientRepository,
    private val visionAnalyzer: IngredientVisionAnalyzer,
    private val familyRecipeService: FamilyRecipeService,
    private val memberService: MemberService,
    private val aiServiceClient: AiServiceClient,
    private val transactionTemplate: TransactionTemplate,
) : FridgeService {
    // AI 호출은 수십 초 걸릴 수 있어 트랜잭션 밖에서 하고, 저장만 트랜잭션으로 묶는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun createScan(
        memberId: Long,
        image: ByteArray,
    ): FridgeScanResDto {
        val candidates = visionAnalyzer.analyze(memberId, image, memberService.findLanguage(memberId))
        return requireNotNull(
            transactionTemplate.execute {
                val scan = fridgeScanRepository.save(FridgeScan(memberId = memberId, recognitionFailed = candidates == null))
                val ingredients =
                    fridgeScanIngredientRepository.saveAll(
                        candidates.orEmpty().map {
                            FridgeScanIngredient(
                                scanId = requireNotNull(scan.id),
                                name = it.name,
                                quantity = it.quantity,
                                unit = it.unit,
                                uncertain = it.uncertain,
                            )
                        },
                    )
                scan.toResDto(ingredients)
            },
        )
    }

    override fun getScan(
        memberId: Long,
        scanId: Long,
    ): FridgeScanResDto {
        val scan = findOwnedScan(memberId, scanId)
        return scan.toResDto(fridgeScanIngredientRepository.findAllByScanId(scanId))
    }

    @Transactional
    override fun updateScanIngredients(
        memberId: Long,
        scanId: Long,
        ingredients: List<String>,
    ): FridgeScanResDto {
        val scan = findOwnedScan(memberId, scanId)
        requireTexts("ingredients", ingredients, MAX_INGREDIENT_NAME_LENGTH)
        val previous = fridgeScanIngredientRepository.findAllByScanId(scanId).associateBy { it.name }
        fridgeScanIngredientRepository.deleteAllByScanId(scanId)
        val saved =
            fridgeScanIngredientRepository.saveAll(
                ingredients.map {
                    FridgeScanIngredient(scanId = scanId, name = it, quantity = previous[it]?.quantity, unit = previous[it]?.unit)
                },
            )
        return scan.toResDto(saved)
    }

    // 저장이 없다. AI 응답을 기다리는 동안 DB 커넥션을 잡지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun recommend(
        memberId: Long,
        ingredients: List<String>,
        excludeTitles: List<String>,
        maxCookMinutes: Int?,
    ): List<RecipeRecommendationResDto> {
        requireTexts("ingredients", ingredients, MAX_INGREDIENT_NAME_LENGTH)
        requireTexts("excludeTitles", excludeTitles, MAX_EXCLUDE_TITLE_LENGTH)
        val familyRecipes =
            familyRecipeService
                .findApprovedFor(
                    FindApprovedFamilyRecipesReqDto(
                        memberId = memberId,
                        ingredients = ingredients,
                        limit = FAMILY_RECIPE_LIMIT + excludeTitles.size,
                    ),
                ).filterNot { isExcludedDish(it.title.take(100), excludeTitles) }
        val language = memberService.findLanguage(memberId)
        // AI 서비스가 내려가 있으면 AiServiceClient가 503을 던진다.
        val response =
            aiServiceClient.call(memberId) {
                it
                    .post()
                    .uri("/v1/recipes")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(withLanguage(toAiRecipeRequest(ingredients, familyRecipes, excludeTitles, maxCookMinutes), language))
                    .retrieve()
                    .body(RecipeResponse::class.java)
            } ?: throw aiServiceClient.failed()
        val notFood = response.notFoodIngredients.orEmpty().toSet()
        // 빈 목록이면 앱이 조건에 맞는 요리가 없을 때와 구분하지 못해 다시 적어 달라고 말할 수 없다.
        if (notFood.containsAll(ingredients)) {
            throw ExpectedException(noFoodMessage(language), HttpStatus.UNPROCESSABLE_ENTITY)
        }
        // AI가 옛 버전이면 두 조건을 무시하므로 받은 뒤에도 뺀다.
        val dishes = response.dishes.filter { !isExcludedDish(it.name, excludeTitles) && fitsCookTime(it, maxCookMinutes) }
        return toRecommendations(dishes, familyRecipes, ingredients, notFood)
    }

    private fun findOwnedScan(
        memberId: Long,
        scanId: Long,
    ): FridgeScan {
        val scan =
            fridgeScanRepository.findById(scanId).orElseThrow {
                ExpectedException("존재하지 않는 스캔입니다.", HttpStatus.NOT_FOUND)
            }
        if (scan.memberId != memberId) {
            throw ExpectedException("본인의 스캔만 바꿀 수 있습니다.", HttpStatus.FORBIDDEN)
        }
        return scan
    }
}

private fun FridgeScan.toResDto(ingredients: List<FridgeScanIngredient>) =
    FridgeScanResDto(
        id = requireNotNull(id),
        ingredients = ingredients.map { it.name },
        createdAt = createdAt,
        candidates = ingredients.map { FridgeCandidateResDto(it.name, it.quantity, it.unit, it.uncertain) },
        recognitionFailed = recognitionFailed,
    )
