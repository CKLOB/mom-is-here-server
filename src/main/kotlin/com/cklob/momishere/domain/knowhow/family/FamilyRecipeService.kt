package com.cklob.momishere.domain.knowhow.family

interface FamilyRecipeService {
    /** 등록하면 대기 상태가 된다. 연결된 가족이 승인해야 추천에 쓰인다. */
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

    fun approve(
        memberId: Long,
        recipeId: Long,
    ): FamilyRecipeResDto

    fun reject(
        memberId: Long,
        recipeId: Long,
    ): FamilyRecipeResDto

    /** 추천용. 본인과 연결된 가족의 승인된 레시피 중 보유 재료가 많이 들어간 것부터 돌려준다. */
    fun findApprovedFor(reqDto: FindApprovedFamilyRecipesReqDto): List<FamilyRecipeResDto>
}
