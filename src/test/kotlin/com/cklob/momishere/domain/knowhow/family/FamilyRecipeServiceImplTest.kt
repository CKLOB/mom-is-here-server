package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 1번은 자녀, 2번은 부모, 3번은 친구다. */
class FamilyRecipeServiceImplTest {
    private val recipes = mock(FamilyRecipeRepository::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val indexService = mock(FamilyKnowledgeIndexService::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply { given(findLanguage(anyLong())).willReturn(MemberLanguage.KO) }
    private val service =
        FamilyRecipeServiceImpl(
            familyRecipeRepository = recipes,
            familyRecipeIngredientRepository = mock(FamilyRecipeIngredientRepository::class.java),
            familyRecipeStepRepository = mock(FamilyRecipeStepRepository::class.java),
            connectService = connectService,
            indexService = indexService,
            notificationService = notificationService,
            memberService = memberService,
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
        )

    private fun connect(
        me: Long,
        vararg others: Pair<Long, RelationType>,
    ) = given(connectService.listConnections(me)).willReturn(
        others.map { (id, relation) ->
            ConnectionResDto(
                id = id,
                counterpartMemberId = id,
                relationType = relation,
                canShareDaily = true,
                parentMemberId = if (relation == RelationType.PARENT) 2L else null,
            )
        },
    )

    private fun recipe(kind: FamilyRecipeKind = FamilyRecipeKind.RECIPE) =
        FamilyRecipe(authorMemberId = 1L, kind = kind, title = "된장찌개", body = "", id = 7L)

    @Test
    fun `친구는 가족 레시피를 보거나 승인할 수 없다`() {
        connect(3L, 1L to RelationType.FRIEND)
        val recipe = recipe()
        given(recipes.findById(7L)).willReturn(Optional.of(recipe))

        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.get(3L, 7L) }.status)
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.approve(3L, 7L) }.status)
        assertEquals(ApprovalStatus.PENDING, recipe.status)
        verifyNoInteractions(notificationService, indexService)
    }

    @Test
    fun `레시피를 올리면 가족에게만, 승인하면 쓴 사람에게 알린다`() {
        connect(1L, 2L to RelationType.PARENT, 3L to RelationType.FRIEND)
        connect(2L, 1L to RelationType.PARENT)
        val recipe = recipe()
        given(recipes.save(any(FamilyRecipe::class.java))).willReturn(recipe)
        given(recipes.findById(7L)).willReturn(Optional.of(recipe))
        given(memberService.findDisplayName(1L)).willReturn("민지")

        service.register(
            1L,
            CreateFamilyRecipeReqDto(
                kind = FamilyRecipeKind.RECIPE,
                title = "된장찌개",
                ingredients = listOf(FamilyRecipeIngredientDto(name = "된장")),
                steps = listOf("끓인다"),
            ),
        )
        service.approve(2L, 7L)

        verify(notificationService).saveNotice(
            2L,
            "엄빠",
            "민지님이 '된장찌개' 레시피를 올렸어요. 노하우 탭의 레시피에서 승인해 주세요.",
            NotificationKind.FAMILY,
            "/knowhow/recipes",
        )
        verify(notificationService).saveNotice(
            1L,
            "엄빠",
            "'된장찌개' 레시피가 승인돼 가족 레시피에 올라갔어요.",
            NotificationKind.FAMILY,
            "/knowhow/recipes",
        )
        verifyNoMoreInteractions(notificationService)
    }

    @Test
    fun `부모가 저장하기로 한 답장은 바로 승인되고 부모의 가족 지식으로 색인된다`() {
        val tip = FamilyRecipe(authorMemberId = 2L, kind = FamilyRecipeKind.TIP, title = "간 맞추기", body = "국간장", id = 7L)
        given(recipes.save(any(FamilyRecipe::class.java))).willReturn(tip)
        given(recipes.findById(7L)).willReturn(Optional.of(tip))

        service.registerAnswerTip(2L, 1L, CreateFamilyRecipeReqDto(kind = FamilyRecipeKind.TIP, title = "간 맞추기", body = "국간장"))

        assertEquals(ApprovalStatus.APPROVED, tip.status)
        assertEquals(1L, tip.reviewedByMemberId)
        assertEquals(2L, tip.indexFamilyId)
        verify(indexService).enqueueItem(2L, 7L)
        verifyNoInteractions(notificationService)
    }
}
