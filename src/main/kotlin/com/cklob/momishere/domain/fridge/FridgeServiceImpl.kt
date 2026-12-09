package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.knowhow.FindKnowledgeGroundingReqDto
import com.cklob.momishere.domain.knowhow.KnowledgeCategory
import com.cklob.momishere.domain.knowhow.KnowledgeService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.knowhow.family.FindApprovedFamilyRecipesReqDto
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

private const val RECOMMENDATION_LIMIT = 5
private const val FAMILY_SOURCE_NAME = "가족 레시피"

@Service
@Transactional(readOnly = true)
class FridgeServiceImpl(
    private val fridgeScanRepository: FridgeScanRepository,
    private val fridgeScanIngredientRepository: FridgeScanIngredientRepository,
    private val visionAnalyzer: IngredientVisionAnalyzer,
    private val knowledgeService: KnowledgeService,
    private val familyRecipeService: FamilyRecipeService,
) : FridgeService {
    @Transactional
    override fun createScan(
        memberId: Long,
        image: ByteArray,
    ): FridgeScanResDto {
        val scan = fridgeScanRepository.save(FridgeScan(memberId = memberId))
        val candidates = visionAnalyzer.analyze(image)
        val ingredients =
            fridgeScanIngredientRepository.saveAll(
                candidates.map { FridgeScanIngredient(scanId = requireNotNull(scan.id), name = it) },
            )
        return scan.toResDto(ingredients)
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

    override fun recommend(
        memberId: Long,
        ingredients: List<String>,
    ): List<RecipeRecommendationResDto> {
        val family =
            familyRecipeService
                .findApprovedFor(
                    FindApprovedFamilyRecipesReqDto(memberId = memberId, ingredients = ingredients, limit = RECOMMENDATION_LIMIT),
                ).map { recipe ->
                    RecipeRecommendationResDto(
                        source = RecipeSource.FAMILY,
                        familyRecipeId = recipe.id,
                        title = recipe.title,
                        matchedIngredients =
                            matchedIngredients(
                                ingredients,
                                recipe.title,
                                recipe.ingredients.joinToString(" ") { it.name },
                            ),
                        sourceName = FAMILY_SOURCE_NAME,
                    )
                }
        if (family.size >= RECOMMENDATION_LIMIT) return family
        val documents =
            knowledgeService.findGrounding(
                FindKnowledgeGroundingReqDto(
                    question = ingredients.joinToString(" "),
                    category = KnowledgeCategory.COOKING,
                    limit = RECOMMENDATION_LIMIT - family.size,
                ),
            )
        return family +
            documents.map { doc ->
                RecipeRecommendationResDto(
                    source = RecipeSource.COMMON,
                    knowledgeDocumentId = doc.id,
                    title = doc.title,
                    matchedIngredients = matchedIngredients(ingredients, doc.title, doc.body),
                    sourceName = doc.sourceName,
                    sourceUrl = doc.sourceUrl,
                )
            }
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
