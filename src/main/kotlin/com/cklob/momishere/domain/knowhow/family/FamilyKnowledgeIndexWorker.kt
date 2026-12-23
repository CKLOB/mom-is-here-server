package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.apis.KnowledgeApi
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.MediaType
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Instant

/** 쌓인 색인 작업을 AI 서비스로 보낸다. 성공하면 지우고, 실패하면 간격을 늘려 다시 시도한다. */
@Component
class FamilyKnowledgeIndexWorker(
    private val taskRepository: FamilyKnowledgeIndexTaskRepository,
    private val familyRecipeRepository: FamilyRecipeRepository,
    private val ingredientRepository: FamilyRecipeIngredientRepository,
    private val stepRepository: FamilyRecipeStepRepository,
    private val aiServiceClient: AiServiceClient,
    private val consentService: ConsentService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // ponytail: 인스턴스 한 대에서 돈다고 본다. 여러 대면 SELECT ... FOR UPDATE SKIP LOCKED로 작업을 잡는다.
    // ponytail: 계속 실패하는 항목은 그 가족의 뒤 작업을 막는다. 순서가 어긋나 삭제가 되살아나는 것보다 낫다. 로그로 알아챈다.
    @Scheduled(fixedDelayString = "\${ai.knowledge-index.interval:PT30S}")
    fun flush() {
        val now = Instant.now()
        taskRepository
            .findAllByOrderByIdAsc()
            .groupBy { it.familyId }
            .values
            .forEach { queue ->
                // 가족별 순서를 지킨다: 앞 작업이 아직 때가 안 됐거나 실패하면 그 가족의 나머지는 다음 주기로 미룬다.
                for (task in queue) {
                    if (task.nextAttemptAt > now || !send(task)) break
                }
            }
    }

    private fun send(task: FamilyKnowledgeIndexTask): Boolean =
        try {
            val familyId = task.familyId.toString()
            val recipeId = task.recipeId
            if (recipeId == null) {
                aiServiceClient.call(task.familyId) { KnowledgeApi(it).deleteFamilyV1KnowledgeFamilyFamilyIdDelete(familyId) }
            } else {
                syncItem(task.familyId, recipeId)
            }
            taskRepository.delete(task)
            true
        } catch (e: Exception) {
            task.attempts += 1
            task.nextAttemptAt = Instant.now().plus(indexRetryDelay(task.attempts))
            task.lastError = e.message?.take(500)
            taskRepository.save(task)
            log.warn("family knowledge index task failed id={} familyId={} attempts={}", task.id, task.familyId, task.attempts, e)
            false
        }

    // 먼저 쌓인 upsert 작업도 보낼 때 동의를 다시 본다. 철회했으면 올리지 않고 삭제로 수렴한다.
    private fun bothAgreed(recipe: FamilyRecipe): Boolean =
        listOfNotNull(recipe.authorMemberId, recipe.reviewedByMemberId).all { consentService.isAgreed(it, ConsentType.FAMILY_CONNECT) }

    private fun syncItem(
        familyId: Long,
        recipeId: Long,
    ) {
        val recipe = familyRecipeRepository.findById(recipeId).orElse(null)
        val itemId = recipeId.toString()
        if (recipe != null && recipe.status == ApprovalStatus.APPROVED && recipe.indexFamilyId == familyId && bothAgreed(recipe)) {
            val item =
                toIndexItem(
                    recipe,
                    ingredientRepository.findAllByRecipeIdInOrderByIdAsc(listOf(recipeId)),
                    stepRepository.findAllByRecipeIdInOrderByStepOrderAsc(listOf(recipeId)),
                )
            // 생성 클라이언트의 upsert는 Item 인터페이스를 받는데, 생성된 FamilyTip·레시피 클래스가 Item을 구현하지 않아 쓸 수 없다. RestClient로 직접 보낸다.
            aiServiceClient.call(familyId) {
                it
                    .put()
                    .uri("/v1/knowledge/family/{familyId}/items/{itemId}", familyId.toString(), itemId)
                    // 정하지 않으면 클래스패스의 YAML 변환기가 먼저 잡혀 AI가 읽지 못한다.
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(item)
                    .retrieve()
                    .toBodilessEntity()
            }
        } else {
            aiServiceClient.call(familyId) {
                KnowledgeApi(it).deleteFamilyItemV1KnowledgeFamilyFamilyIdItemsItemIdDelete(familyId.toString(), itemId)
            }
        }
    }
}

/** `AI_KNOWLEDGE_INDEX_REBUILD=true`로 켜고 한 번 띄우면 색인 전체 재구축 작업을 쌓는다. 끝나면 다시 끈다. */
@Component
@ConditionalOnProperty("ai.knowledge-index.rebuild", havingValue = "true")
class FamilyKnowledgeIndexRebuildRunner(
    private val indexService: FamilyKnowledgeIndexService,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        log.info("family knowledge index rebuild enqueued items={}", indexService.rebuildAll())
    }
}
