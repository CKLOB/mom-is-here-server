package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import com.cklob.momishere.domain.connect.ConnectionDeletedEvent
import com.cklob.momishere.domain.consent.ConsentRevokedEvent
import com.cklob.momishere.domain.consent.ConsentType
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 가족 지식을 AI 색인에 맞추는 작업을 DB에 쌓는다 (ADR 0017). 보내는 일은 [FamilyKnowledgeIndexWorker]가 한다.
 * 호출한 쪽의 트랜잭션에 함께 묶이므로, 승인·철회가 커밋되면 작업도 반드시 남는다.
 */
@Service
class FamilyKnowledgeIndexService(
    private val taskRepository: FamilyKnowledgeIndexTaskRepository,
    private val familyRecipeRepository: FamilyRecipeRepository,
) {
    /** 항목을 DB 상태대로 맞춘다. 승인됐으면 upsert, 아니면 delete다. */
    @Transactional
    fun enqueueItem(
        familyId: Long,
        recipeId: Long,
    ) {
        taskRepository.save(FamilyKnowledgeIndexTask(familyId = familyId, recipeId = recipeId))
    }

    @Transactional
    fun enqueueFamilyDelete(familyId: Long) {
        taskRepository.save(FamilyKnowledgeIndexTask(familyId = familyId))
    }

    /** 연결을 끊으면 두 사람 사이에서 승인된 항목을 색인에서 뺀다. */
    @EventListener
    @Transactional
    fun onConnectionDeleted(event: ConnectionDeletedEvent) {
        val pair = setOf(event.memberLowId, event.memberHighId)
        familyRecipeRepository
            .findAllByIndexFamilyIdIn(pair)
            .filter { it.authorMemberId in pair && it.reviewedByMemberId in pair }
            .forEach(::dropFromIndex)
    }

    /** 가족 연결 동의를 철회하면 그 회원이 가족이거나 작성자이거나 승인한 항목을 모두 색인에서 뺀다. */
    @EventListener
    @Transactional
    fun onConsentRevoked(event: ConsentRevokedEvent) {
        if (event.consentType == ConsentType.FAMILY_CONNECT) dropMember(event.memberId)
    }

    /** 탈퇴하면 DB 행(ON DELETE CASCADE)만으로는 AI 색인이 남으므로 회원 행을 지우기 전에 작업을 남긴다. */
    @EventListener
    @Transactional
    fun onMemberWithdrawn(event: MemberWithdrawnEvent) = dropMember(event.memberId)

    /**
     * 색인 전체 재구축: 가족마다 전체 삭제 뒤 server 원본(색인 대상 항목)을 모두 upsert한다.
     * 가족별 작업 순서는 지켜지므로 삭제가 upsert보다 먼저 간다. 재구축 중에는 그 가족의 가족 지식 검색이 잠시 비어 있다.
     */
    @Transactional
    fun rebuildAll(): Int {
        val items = familyRecipeRepository.findAllByIndexFamilyIdNotNull()
        items.mapNotNull { it.indexFamilyId }.distinct().forEach(::enqueueFamilyDelete)
        items.forEach { enqueueItem(requireNotNull(it.indexFamilyId), requireNotNull(it.id)) }
        return items.size
    }

    private fun dropMember(memberId: Long) {
        familyRecipeRepository.findIndexedInvolving(memberId).forEach(::dropFromIndex)
        enqueueFamilyDelete(memberId)
    }

    // ponytail: 이 회원이 familyId인 항목도 항목별 삭제를 보낸다. 가족 전체 삭제와 겹치지만 DELETE는 멱등이고 코드가 짧다.
    private fun dropFromIndex(recipe: FamilyRecipe) {
        val familyId = recipe.indexFamilyId ?: return
        recipe.indexFamilyId = null
        enqueueItem(familyId, requireNotNull(recipe.id))
    }
}
