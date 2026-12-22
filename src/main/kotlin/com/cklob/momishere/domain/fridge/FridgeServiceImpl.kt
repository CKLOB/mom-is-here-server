package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.knowhow.family.FindApprovedFamilyRecipesReqDto
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.RecipeResponse
import com.cklob.momishere.global.ai.withLanguage
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

// AI 서비스 familyRecipes 최대 개수
private const val FAMILY_RECIPE_LIMIT = 20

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
                val scan = fridgeScanRepository.save(FridgeScan(memberId = memberId))
                val ingredients =
                    fridgeScanIngredientRepository.saveAll(
                        candidates.map { FridgeScanIngredient(scanId = requireNotNull(scan.id), name = it) },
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
        fridgeScanIngredientRepository.deleteAllByScanId(scanId)
        val saved = fridgeScanIngredientRepository.saveAll(ingredients.map { FridgeScanIngredient(scanId = scanId, name = it) })
        return scan.toResDto(saved)
    }

    // 저장이 없다. AI 응답을 기다리는 동안 DB 커넥션을 잡지 않는다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun recommend(
        memberId: Long,
        ingredients: List<String>,
    ): List<RecipeRecommendationResDto> {
        val familyRecipes =
            familyRecipeService.findApprovedFor(
                FindApprovedFamilyRecipesReqDto(memberId = memberId, ingredients = ingredients, limit = FAMILY_RECIPE_LIMIT),
            )
        val language = memberService.findLanguage(memberId)
        // AI 서비스가 내려가 있으면 AiServiceClient가 503을 던진다.
        val response =
            aiServiceClient.call(memberId) {
                it
                    .post()
                    .uri("/v1/recipes")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(withLanguage(toAiRecipeRequest(ingredients, familyRecipes), language))
                    .retrieve()
                    .body(RecipeResponse::class.java)
            } ?: throw aiServiceClient.failed()
        return toRecommendations(response.dishes, familyRecipes)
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
    )
