package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anySet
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
import kotlin.test.assertNull

/** 1번은 자녀, 2번은 부모, 3번은 친구다. */
class FamilyRecipeServiceImplTest {
    private val recipes = mock(FamilyRecipeRepository::class.java)
    private val ingredients = mock(FamilyRecipeIngredientRepository::class.java)
    private val steps = mock(FamilyRecipeStepRepository::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val indexService = mock(FamilyKnowledgeIndexService::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply { given(findLanguage(anyLong())).willReturn(MemberLanguage.KO) }
    private val consentService = mock(ConsentService::class.java)
    private val cloneService = mock(CloneService::class.java)
    private val service =
        FamilyRecipeServiceImpl(
            familyRecipeRepository = recipes,
            familyRecipeIngredientRepository = ingredients,
            familyRecipeStepRepository = steps,
            connectService = connectService,
            indexService = indexService,
            notificationService = notificationService,
            memberService = memberService,
            consentService = consentService,
            cloneService = cloneService,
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
    fun `쓴 사람이나 승인한 사람이 가족 연결 동의를 철회하면 AI에 레시피 제목을 주지 않는다`() {
        connect(1L, 2L to RelationType.PARENT, 3L to RelationType.FRIEND)

        // 부모가 쓴 것, 내가 쓰고 부모가 승인한 것, 내가 쓰고 연결을 끊은 4번이 승인한 것
        given(recipes.findAllByAuthorMemberIdInAndStatusOrderByIdDesc(listOf(2L, 1L), ApprovalStatus.APPROVED)).willReturn(
            listOf(
                approved("된장찌개", 2L, 1L),
                approved("김밥", 1L, 2L),
                approved("잡채", 1L, 4L),
                approved("팁", 2L, 1L, FamilyRecipeKind.TIP),
            ),
        )
        val agreed = mutableSetOf(1L, 2L, 4L)
        given(consentService.isAgreed(anyLong(), eqType(ConsentType.FAMILY_CONNECT))).willAnswer { it.getArgument<Long>(0) in agreed }

        assertEquals(listOf("된장찌개", "김밥", "잡채"), service.findTitlesForAi(1L))
        assertEquals(listOf("된장찌개"), service.findForAi(1L, listOf("된장찌개", "팁", "없는 것")).map { it.title })
        agreed -= 2L
        assertEquals(listOf("잡채"), service.findTitlesForAi(1L))
        assertEquals(emptyList(), service.findForAi(1L, listOf("된장찌개", "김밥")))
        agreed += 2L
        agreed -= 4L
        assertEquals(listOf("된장찌개", "김밥"), service.findTitlesForAi(1L))
    }

    private fun approved(
        title: String,
        author: Long,
        reviewer: Long?,
        kind: FamilyRecipeKind = FamilyRecipeKind.RECIPE,
        id: Long? = author * 10 + (reviewer ?: 0L),
    ) = FamilyRecipe(authorMemberId = author, kind = kind, title = title, body = "", id = id).apply {
        status = ApprovalStatus.APPROVED
        reviewedByMemberId = reviewer
    }

    @Test
    fun `추천용 레시피도 쓴 사람과 승인한 사람이 지금 둘 다 동의한 것만 준다`() {
        connect(1L, 2L to RelationType.PARENT, 3L to RelationType.FRIEND)
        given(recipes.findAllByAuthorMemberIdInAndStatusOrderByIdDesc(listOf(2L, 1L), ApprovalStatus.APPROVED)).willReturn(
            listOf(approved("된장찌개", 2L, 1L, id = 13L), approved("김밥", 1L, 2L, id = 12L), approved("잡채", 1L, 4L, id = 11L)),
        )
        given(ingredients.findAllByRecipeIdInOrderByIdAsc(anyList())).willAnswer { call ->
            call.getArgument<List<Long>>(0).map { FamilyRecipeIngredient(it, "두부") }
        }
        val agreed = mutableSetOf(1L, 2L, 4L)
        given(consentService.isAgreed(anyLong(), eqType(ConsentType.FAMILY_CONNECT))).willAnswer { it.getArgument<Long>(0) in agreed }

        fun titles(limit: Int = 20) = service.findApprovedFor(FindApprovedFamilyRecipesReqDto(1L, listOf("두부"), limit)).map { it.title }

        assertEquals(listOf("된장찌개", "김밥", "잡채"), titles())
        agreed -= 2L
        assertEquals(listOf("잡채"), titles())
        // 뺀 레시피가 개수 제한을 차지하지 않는다
        assertEquals(listOf("잡채"), titles(limit = 1))
        agreed += 2L
        agreed -= 1L
        assertEquals(emptyList(), titles())
    }

    @Test
    fun `승인한 사람이 탈퇴하거나 쓴 사람과 연결을 끊으면 레시피를 추천과 AI에 쓰지 않는다`() {
        given(consentService.isAgreed(anyLong(), eqType(ConsentType.FAMILY_CONNECT))).willReturn(true)
        given(ingredients.findAllByRecipeIdInOrderByIdAsc(anyList())).willAnswer { call ->
            call.getArgument<List<Long>>(0).map { FamilyRecipeIngredient(it, "두부") }
        }
        // 부모와 연결을 끊어 내 글만 남았다. 승인한 사람이 탈퇴하면 ON DELETE SET NULL로 승인자가 비워진다.
        connect(1L)
        given(recipes.findAllByAuthorMemberIdInAndStatusOrderByIdDesc(listOf(1L), ApprovalStatus.APPROVED)).willReturn(
            listOf(approved("탈퇴한 부모가 승인한 김밥", 1L, null, id = 12L), approved("잡채", 1L, 4L, id = 11L)),
        )
        given(recipes.findAllByAuthorMemberIdInAndStatusOrderByIdDesc(listOf(2L, 1L), ApprovalStatus.APPROVED)).willReturn(
            listOf(approved("된장찌개", 2L, 1L, id = 13L)),
        )

        assertEquals(
            listOf("잡채"),
            service.findApprovedFor(FindApprovedFamilyRecipesReqDto(1L, listOf("두부"), 20)).map { it.title },
        )
        assertEquals(listOf("잡채"), service.findTitlesForAi(1L))
        assertEquals(listOf("잡채"), service.findForAi(1L, listOf("탈퇴한 부모가 승인한 김밥", "잡채", "된장찌개")).map { it.title })
    }

    @Test
    fun `답변의 근거였던 팁과 레시피는 지금의 연결과 동의로 다시 판단한다`() {
        connect(1L, 2L to RelationType.PARENT, 3L to RelationType.FRIEND)
        connect(9L)
        val parentTip = approved("부모 팁", 2L, 1L, FamilyRecipeKind.TIP, id = 11L)
        // 형제(5번)와는 연결되지 않았지만 부모의 색인에서 찾은 글이다.
        val siblingRecipe = approved("형제 레시피", 5L, 2L, id = 12L).apply { indexFamilyId = 2L }
        val items =
            listOf(
                parentTip,
                siblingRecipe,
                approved("친구 레시피", 3L, 2L, id = 13L),
                approved("탈퇴한 사람이 승인한 글", 1L, null, id = 14L),
                approved("고쳐서 다시 승인을 기다리는 글", 2L, 1L, id = 15L).apply { status = ApprovalStatus.PENDING },
            )
        given(recipes.findAllById(anySet())).willAnswer { call -> items.filter { it.id in call.getArgument<Set<Long>>(0) } }
        val agreed = mutableSetOf(1L, 2L, 3L, 5L)
        given(consentService.isAgreed(anyLong(), eqType(ConsentType.FAMILY_CONNECT))).willAnswer { it.getArgument<Long>(0) in agreed }
        // 16번은 삭제됐거나 쓴 사람이 탈퇴해 없는 글이다.
        val ids = (11L..16L).toList()

        assertEquals(setOf(11L, 12L), service.findUsableIdsForAi(1L, ids))
        assertEquals(emptySet(), service.findUsableIdsForAi(9L, ids))
        agreed -= 5L
        assertEquals(setOf(11L), service.findUsableIdsForAi(1L, ids))
        agreed += 5L
        agreed -= 2L
        assertEquals(emptySet(), service.findUsableIdsForAi(1L, ids))
        agreed += 2L
        connect(1L)
        assertEquals(emptySet(), service.findUsableIdsForAi(1L, ids))
    }

    @Test
    fun `가족 팁은 추천에는 쓰고 AI에 주는 레시피 제목과 본문에서는 뺀다`() {
        connect(1L, 2L to RelationType.PARENT)
        given(consentService.isAgreed(anyLong(), eqType(ConsentType.FAMILY_CONNECT))).willReturn(true)
        given(recipes.findAllByAuthorMemberIdInAndStatusOrderByIdDesc(listOf(2L, 1L), ApprovalStatus.APPROVED)).willReturn(
            listOf(approved("두부 보관", 2L, 1L, FamilyRecipeKind.TIP, id = 14L), approved("된장찌개", 2L, 1L, id = 13L)),
        )
        given(ingredients.findAllByRecipeIdInOrderByIdAsc(anyList())).willAnswer { call ->
            call.getArgument<List<Long>>(0).map { FamilyRecipeIngredient(it, "두부") }
        }

        assertEquals(
            listOf("두부 보관", "된장찌개"),
            service.findApprovedFor(FindApprovedFamilyRecipesReqDto(1L, listOf("두부"), 20)).map { it.title },
        )
        assertEquals(listOf("된장찌개"), service.findTitlesForAi(1L))
        assertEquals(listOf("된장찌개"), service.findForAi(1L, listOf("두부 보관", "된장찌개")).map { it.title })
    }

    private fun eqType(type: ConsentType): ConsentType {
        org.mockito.Mockito.eq(type)
        return type
    }

    @Test
    fun `친구는 가족 레시피를 보거나 승인할 수 없다`() {
        connect(3L, 1L to RelationType.FRIEND)
        val recipe = recipe()
        given(recipes.findById(7L)).willReturn(Optional.of(recipe))
        given(recipes.findLockedById(7L)).willReturn(recipe)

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
        given(recipes.findLockedById(7L)).willReturn(recipe)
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

    private val edited =
        CreateFamilyRecipeReqDto(
            kind = FamilyRecipeKind.RECIPE,
            title = "청국장찌개",
            ingredients = listOf(FamilyRecipeIngredientDto(name = "청국장")),
            steps = listOf("끓인다"),
            cookMinutes = 20,
        )

    private fun approvedRecipe() =
        recipe().apply {
            status = ApprovalStatus.APPROVED
            reviewedByMemberId = 2L
            indexFamilyId = 2L
        }

    private fun stubContent() {
        given(ingredients.saveAll(anyList<FamilyRecipeIngredient>())).willAnswer { it.getArgument(0) }
        given(steps.saveAll(anyList<FamilyRecipeStep>())).willAnswer { it.getArgument(0) }
    }

    @Test
    fun `승인된 레시피를 고치면 승인을 거두고 색인에서 빼고 가족에게 다시 승인을 요청한다`() {
        connect(1L, 2L to RelationType.PARENT, 3L to RelationType.FRIEND)
        stubContent()
        val recipe = approvedRecipe()
        given(recipes.findLockedById(7L)).willReturn(recipe)
        given(memberService.findDisplayName(1L)).willReturn("민지")

        val res = service.update(1L, 7L, edited)

        assertEquals("청국장찌개", res.title)
        assertEquals(20, res.cookMinutes)
        assertEquals(ApprovalStatus.PENDING, res.status)
        assertNull(res.reviewedByMemberId)
        assertEquals(ApprovalStatus.PENDING, recipe.status)
        assertNull(recipe.indexFamilyId)
        verify(ingredients).deleteAllByRecipeId(7L)
        verify(steps).deleteAllByRecipeId(7L)
        verify(indexService).enqueueItem(2L, 7L)
        verify(notificationService).saveNotice(
            2L,
            "엄빠",
            "민지님이 '청국장찌개' 레시피를 고쳤어요. 노하우 탭의 레시피에서 다시 승인해 주세요.",
            NotificationKind.FAMILY,
            "/knowhow/recipes",
        )
        verifyNoMoreInteractions(notificationService)
    }

    @Test
    fun `승인하는 사람이 본 뒤 고친 레시피는 승인하거나 거절할 수 없다`() {
        connect(2L, 1L to RelationType.PARENT)
        stubContent()
        val recipe = recipe()
        given(recipes.findLockedById(7L)).willReturn(recipe)

        assertEquals(2, service.update(1L, 7L, edited).version)

        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.approve(2L, 7L, 1) }.status)
        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.reject(2L, 7L, 1) }.status)
        assertEquals(ApprovalStatus.PENDING, recipe.status)
        verifyNoInteractions(indexService, notificationService)

        assertEquals(ApprovalStatus.APPROVED, service.approve(2L, 7L, 2).status)
    }

    @Test
    fun `버전을 보내지 않으면 고치지 않은 레시피만 승인하거나 거절할 수 있다`() {
        connect(2L, 1L to RelationType.PARENT)
        val changed = recipe().apply { version = 2 }
        given(recipes.findLockedById(7L)).willReturn(changed)

        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.approve(2L, 7L) }.status)
        assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { service.reject(2L, 7L) }.status)
        assertEquals(ApprovalStatus.PENDING, changed.status)

        given(recipes.findLockedById(7L)).willReturn(recipe())
        assertEquals(ApprovalStatus.APPROVED, service.approve(2L, 7L).status)
        given(recipes.findLockedById(7L)).willReturn(recipe())
        assertEquals(ApprovalStatus.REJECTED, service.reject(2L, 7L).status)
    }

    @Test
    fun `바뀐 내용이 없으면 승인을 유지하고, 승인 대기 중에 고치면 다시 알리지 않는다`() {
        stubContent()
        val approved = approvedRecipe()
        given(recipes.findLockedById(7L)).willReturn(approved)
        given(ingredients.findAllByRecipeIdInOrderByIdAsc(listOf(7L))).willReturn(listOf(FamilyRecipeIngredient(7L, "된장")))
        given(steps.findAllByRecipeIdInOrderByStepOrderAsc(listOf(7L))).willReturn(listOf(FamilyRecipeStep(7L, 1, "끓인다")))
        val same = edited.copy(title = "된장찌개", ingredients = listOf(FamilyRecipeIngredientDto(name = "된장")), cookMinutes = null)

        assertEquals(ApprovalStatus.APPROVED, service.update(1L, 7L, same).status)
        assertEquals(2L, approved.indexFamilyId)

        given(recipes.findLockedById(7L)).willReturn(recipe())
        assertEquals("청국장찌개", service.update(1L, 7L, edited).title)
        verifyNoInteractions(indexService, notificationService)
    }

    @Test
    fun `레시피를 지우면 색인에서도 뺀다`() {
        val recipe = approvedRecipe()
        given(recipes.findLockedById(7L)).willReturn(recipe)

        service.delete(1L, 7L)

        verify(recipes).delete(recipe)
        verify(indexService).enqueueItem(2L, 7L)
    }

    @Test
    fun `승인한 가족도 남의 레시피는 고치거나 지울 수 없고 종류는 바꿀 수 없다`() {
        val recipe = approvedRecipe()
        given(recipes.findLockedById(7L)).willReturn(recipe)

        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.update(2L, 7L, edited) }.status)
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.delete(2L, 7L) }.status)
        val asTip = edited.copy(kind = FamilyRecipeKind.TIP, body = "본문")
        assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { service.update(1L, 7L, asTip) }.status)
        assertEquals("된장찌개", recipe.title)
        verifyNoInteractions(indexService, notificationService)
    }

    @Test
    fun `부모가 클론을 끄면 그 부모의 글과 색인을 그 자녀의 AI에 쓰지 않고 다시 켜면 쓴다`() {
        connect(1L, 2L to RelationType.PARENT, 6L to RelationType.PARENT)
        connect(5L, 2L to RelationType.PARENT)
        given(consentService.isAgreed(anyLong(), eqType(ConsentType.FAMILY_CONNECT))).willReturn(true)
        val items =
            listOf(
                approved("끈 부모 글", 2L, 1L, id = 11L).apply { indexFamilyId = 2L },
                approved("형제 글", 5L, 2L, id = 12L).apply { indexFamilyId = 2L },
                approved("내 글", 1L, 2L, id = 13L).apply { indexFamilyId = 2L },
                approved("다른 부모 글", 6L, 1L, id = 14L).apply { indexFamilyId = 6L },
            )
        given(recipes.findAllById(anySet())).willAnswer { call -> items.filter { it.id in call.getArgument<Set<Long>>(0) } }
        given(recipes.findAllByAuthorMemberIdInAndStatusOrderByIdDesc(anyList(), eqStatus(ApprovalStatus.APPROVED)))
            .willAnswer { call -> items.filter { it.authorMemberId in call.getArgument<List<Long>>(0) } }
        val ids = (11L..14L).toList()

        given(cloneService.findPausedParentIds(1L)).willReturn(setOf(2L))
        assertEquals(setOf(13L, 14L), service.findUsableIdsForAi(1L, ids))
        assertEquals(listOf("내 글", "다른 부모 글"), service.findTitlesForAi(1L))
        assertEquals(emptyList(), service.findForAi(1L, listOf("끈 부모 글")))
        // 다른 자녀의 클론은 끄지 않았다.
        assertEquals(setOf(11L, 12L, 13L), service.findUsableIdsForAi(5L, ids))

        given(cloneService.findPausedParentIds(1L)).willReturn(emptySet())
        assertEquals(ids.toSet(), service.findUsableIdsForAi(1L, ids))
        assertEquals(listOf("끈 부모 글", "내 글", "다른 부모 글"), service.findTitlesForAi(1L))
    }

    private fun eqStatus(status: ApprovalStatus): ApprovalStatus {
        org.mockito.Mockito.eq(status)
        return status
    }
}
