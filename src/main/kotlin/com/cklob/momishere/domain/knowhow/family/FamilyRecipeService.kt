package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.connect.ConnectionResDto

interface FamilyRecipeService {
    /** 회원이 올린 글을 볼 수 있는 연결된 가족. 친구는 뺀다. */
    fun findAudience(memberId: Long): List<ConnectionResDto>

    /** 등록하면 대기 상태가 된다. 연결된 가족이 승인해야 추천에 쓰인다. 부른 쪽 트랜잭션이 있으면 함께 커밋되고, 알림은 커밋한 뒤 보낸다. */
    fun register(
        memberId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto

    /** 부모가 답장을 가족 노하우로 저장하기로 한 경우다. 부모가 저장에 동의했고 물어본 자녀가 받은 답이라 바로 승인하고 색인한다. */
    fun registerAnswerTip(
        parentMemberId: Long,
        childMemberId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto

    /** 본인과 연결된 가족이 등록한 레시피를 최신순으로 찾는다. */
    fun query(
        memberId: Long,
        reqDto: QueryFamilyRecipeReqDto,
    ): List<FamilyRecipeResDto>

    fun get(
        memberId: Long,
        recipeId: Long,
    ): FamilyRecipeResDto

    /** 트랜잭션과 알림은 [register]와 같다. 본인 글의 내용을 모두 바꾼다. 바뀌면 승인을 거두고 색인에서 뺀 뒤 다시 승인받는다. 존재하지 않거나 본인 글이 아니면 404다. */
    fun update(
        memberId: Long,
        recipeId: Long,
        reqDto: CreateFamilyRecipeReqDto,
    ): FamilyRecipeResDto

    /** 본인 글을 지우고 색인에서도 뺀다. 존재하지 않거나 본인 글이 아니면 404다. */
    fun delete(
        memberId: Long,
        recipeId: Long,
    )

    /** [version]은 승인하는 사람이 본 내용의 버전이다. 지금 내용과 다르면 409다. 없으면 1로 봐서, 보내지 않는 옛 앱은 고치지 않은 레시피만 승인할 수 있다. */
    fun approve(
        memberId: Long,
        recipeId: Long,
        version: Int? = null,
    ): FamilyRecipeResDto

    /** [version]은 [approve]와 같다. */
    fun reject(
        memberId: Long,
        recipeId: Long,
        version: Int? = null,
    ): FamilyRecipeResDto

    /** 채팅과 통화의 AI에 알려 줄 레시피 제목을 최신순으로 돌려준다. 쓴 사람이나 승인한 사람이 가족 연결 동의를 철회한 레시피와 클론을 끈 부모의 레시피는 뺀다. */
    fun findTitlesForAi(memberId: Long): List<String>

    /** 제목이 [titles]에 있는 레시피의 본문을 최신순으로 돌려준다. 볼 수 있는 레시피는 [findTitlesForAi]와 같다. */
    fun findForAi(
        memberId: Long,
        titles: Collection<String>,
    ): List<FamilyRecipeResDto>

    /**
     * AI 답변의 근거였던 팁·레시피 [ids] 중 지금도 [memberId]의 AI에 써도 되는 것만 돌려준다.
     * 연결된 부모의 색인에 있는 글은 쓴 사람(형제)과 직접 연결되지 않아도 쓸 수 있다.
     */
    fun findUsableIdsForAi(
        memberId: Long,
        ids: Collection<Long>,
    ): Set<Long>

    /** 추천용. 본인과 연결된 가족의 승인된 레시피 중 보유 재료가 많이 들어간 것부터 돌려준다. 쓸 수 없는 레시피는 [findTitlesForAi]처럼 뺀다. */
    fun findApprovedFor(reqDto: FindApprovedFamilyRecipesReqDto): List<FamilyRecipeResDto>
}
