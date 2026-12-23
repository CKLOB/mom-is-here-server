package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.ai.client.models.AppKnowledgeSchemasFamilyRecipe
import com.cklob.momishere.global.ai.client.models.FamilyTip
import com.cklob.momishere.global.ai.client.models.Ingredient
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Duration

/** AI에 넘겨도 되는 글인지. 승인됐고, 쓴 사람과 승인한 사람이 지금 둘 다 가족 연결에 동의해야 한다. 승인한 사람이 탈퇴하면 승인자가 null이 되므로 쓰지 않는다. */
fun isUsableByAi(
    recipe: FamilyRecipe,
    consentService: ConsentService,
): Boolean =
    recipe.status == ApprovalStatus.APPROVED &&
        listOf(recipe.authorMemberId, recipe.reviewedByMemberId)
            .all { it != null && consentService.isAgreed(it, ConsentType.FAMILY_CONNECT) }

/** 작성자와 연결된 가족만, 대기 중인 레시피를 승인·거절할 수 있다. 연결되지 않은 사람에게는 없는 레시피로 보인다. */
fun requireReviewable(
    reviewerId: Long,
    authorId: Long,
    connectedIds: Collection<Long>,
    status: ApprovalStatus,
) {
    if (reviewerId == authorId) {
        throw ExpectedException("본인이 등록한 레시피는 승인할 수 없습니다.", HttpStatus.FORBIDDEN)
    }
    if (authorId !in connectedIds) {
        throw ExpectedException("존재하지 않는 레시피입니다.", HttpStatus.NOT_FOUND)
    }
    if (status != ApprovalStatus.PENDING) {
        throw ExpectedException("이미 처리된 레시피입니다.", HttpStatus.CONFLICT)
    }
}

fun invalidContentReason(
    kind: FamilyRecipeKind,
    body: String,
    ingredientCount: Int,
    stepCount: Int,
): String? =
    when {
        kind == FamilyRecipeKind.RECIPE && ingredientCount == 0 -> "레시피는 재료가 1개 이상이어야 합니다."
        kind == FamilyRecipeKind.RECIPE && stepCount == 0 -> "레시피는 조리 단계가 1개 이상이어야 합니다."
        kind == FamilyRecipeKind.TIP && body.isBlank() -> "팁은 본문이 있어야 합니다."
        else -> null
    }

fun matchesKeyword(
    recipe: FamilyRecipeResDto,
    keyword: String?,
): Boolean {
    val k = keyword?.trim()?.takeIf { it.isNotEmpty() } ?: return true
    return recipe.title.contains(k, ignoreCase = true) ||
        recipe.body.contains(k, ignoreCase = true) ||
        recipe.ingredients.any { it.name.contains(k, ignoreCase = true) }
}

/** 보유 재료가 재료 이름에 많이 들어간 레시피부터. 하나도 없으면 뺀다. 같은 개수는 입력 순서를 지킨다. */
fun rankByIngredientMatch(
    recipes: List<FamilyRecipeResDto>,
    ingredients: List<String>,
): List<FamilyRecipeResDto> {
    val wanted = ingredients.map { it.trim() }.filter { it.isNotEmpty() }
    return recipes
        .map { recipe -> recipe to wanted.count { w -> recipe.ingredients.any { it.name.contains(w, ignoreCase = true) } } }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .map { it.first }
}

/** AI 색인의 familyId. PARENT 연결의 부모 쪽 회원이다. PARENT가 아닌 연결은 색인하지 않는다(null) (ADR 0017). */
fun indexFamilyIdOf(parentMemberId: Long?): Long? = parentMemberId

/** AI 색인에 올릴 항목(FamilyTip 또는 AppKnowledgeSchemasFamilyRecipe). AI는 content가 비면 받지 않으므로 레시피 설명이 없으면 제목을 쓴다. */
fun toIndexItem(
    recipe: FamilyRecipe,
    ingredients: List<FamilyRecipeIngredient>,
    steps: List<FamilyRecipeStep>,
): Any =
    when (recipe.kind) {
        FamilyRecipeKind.TIP -> FamilyTip(kind = FamilyTip.Kind.TIP, title = recipe.title, content = recipe.body)
        FamilyRecipeKind.RECIPE ->
            AppKnowledgeSchemasFamilyRecipe(
                kind = AppKnowledgeSchemasFamilyRecipe.Kind.RECIPE,
                title = recipe.title,
                content = indexContent(recipe),
                ingredients = ingredients.map { Ingredient(name = it.name, amount = it.quantity) },
                steps = steps.sortedBy { it.stepOrder }.map { it.content },
            )
    }

/** AI 레시피 항목에는 조리 시간 필드가 없어 설명 앞에 적는다. AI가 받는 길이(5000자)를 넘으면 뒤를 자른다. */
private fun indexContent(recipe: FamilyRecipe): String =
    listOfNotNull(recipe.cookMinutes?.let { "조리 시간 ${it}분" }, recipe.body.ifBlank { recipe.title }).joinToString("\n").take(5000)

/** 색인 작업 재시도 간격: 30초에서 시작해 두 배씩, 최대 1시간. */
fun indexRetryDelay(attempts: Int): Duration = Duration.ofSeconds(30L shl attempts.coerceIn(0, 7)).coerceAtMost(Duration.ofHours(1))

private fun Duration.coerceAtMost(max: Duration): Duration = if (this > max) max else this

fun recipeRequestedMessage(
    language: MemberLanguage,
    authorName: String?,
    title: String,
): String =
    when (language) {
        MemberLanguage.KO -> "${authorName?.let { "${it}님" } ?: "가족"}이 '$title' 레시피를 올렸어요. 노하우 탭의 레시피에서 승인해 주세요."
        MemberLanguage.EN -> "${authorName ?: "Your family"} added a recipe, \"$title\". Review it under recipes in the Know-how tab."
        MemberLanguage.JA -> "${authorName?.let { "${it}さん" } ?: "ご家族"}がレシピ「$title」を登録しました。ノウハウタブのレシピで承認してください。"
    }

fun recipeEditedMessage(
    language: MemberLanguage,
    authorName: String?,
    title: String,
): String =
    when (language) {
        MemberLanguage.KO -> "${authorName?.let { "${it}님" } ?: "가족"}이 '$title' 레시피를 고쳤어요. 노하우 탭의 레시피에서 다시 승인해 주세요."
        MemberLanguage.EN -> "${authorName ?: "Your family"} edited the recipe \"$title\". Review it again in the Know-how tab."
        MemberLanguage.JA -> "${authorName?.let { "${it}さん" } ?: "ご家族"}がレシピ「$title」を変更しました。ノウハウタブのレシピでもう一度承認してください。"
    }

fun recipeReviewedMessage(
    language: MemberLanguage,
    title: String,
    approved: Boolean,
): String =
    when (language) {
        MemberLanguage.KO -> if (approved) "'$title' 레시피가 승인돼 가족 레시피에 올라갔어요." else "'$title' 레시피가 승인되지 않았어요."
        MemberLanguage.EN -> if (approved) "Your recipe \"$title\" was approved." else "Your recipe \"$title\" wasn't approved."
        MemberLanguage.JA -> if (approved) "レシピ「$title」が承認されました。" else "レシピ「$title」は承認されませんでした。"
    }
