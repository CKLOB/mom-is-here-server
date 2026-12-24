package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.invocation.InvocationOnMock
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class GuideServiceImplTest {
    private val guides = mock(LifeGuideRepository::class.java)
    private val routines = mock(RoutineService::class.java)
    private val service =
        GuideServiceImpl(
            lifeGuideRepository = guides,
            lifeGuideItemRepository = mock(LifeGuideItemRepository::class.java, ::saved),
            lifeGuideSourceRepository = mock(LifeGuideSourceRepository::class.java, ::saved),
            routineService = routines,
            aiStyleService = mock(AiStyleService::class.java),
            memberService = mock(MemberService::class.java),
            aiServiceClient = mock(AiServiceClient::class.java),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
        )
    private val guide = LifeGuide(memberId = 1L, title = "이불 빨래", routineTaskId = 3L, id = 10L)

    @Test
    fun `내 가이드 목록은 요청한 페이지의 요약을 돌려준다`() {
        val pageable = PageRequest.of(1, 5)
        given(guides.findByMemberIdOrderByIdDesc(1L, pageable)).willReturn(PageImpl(listOf(guide), pageable, 6))

        val page = service.queryGuides(1L, QueryGuideReqDto(page = 1, size = 5))

        assertEquals(6, page.totalElements)
        assertEquals(listOf(guide.toSummaryResDto()), page.content)
    }

    @Test
    fun `본인의 가이드만 지울 수 있다`() {
        given(guides.findById(10L)).willReturn(Optional.of(guide))

        assertEquals(HttpStatus.FORBIDDEN, assertFailsWith<ExpectedException> { service.deleteGuide(2L, 10L) }.status)
        verify(guides, never()).delete(guide)

        service.deleteGuide(1L, 10L)
        verify(guides).delete(guide)
    }

    @Test
    fun `다른 회원의 가이드는 없는 것과 같다`() {
        given(guides.findById(10L)).willReturn(Optional.of(guide))

        assertEquals("이불 빨래", service.findGuide(1L, 10L)?.title)
        assertNull(service.findGuide(2L, 10L))
    }

    @Test
    fun `지운 가이드를 되살리면 체크와 순서는 그대로이고 없어진 작업의 연결만 뺀다`() {
        val savedGuides = mutableListOf<LifeGuide>()
        given(guides.save(any(LifeGuide::class.java))).willAnswer { call ->
            val new = call.getArgument<LifeGuide>(0)
            savedGuides += new
            LifeGuide(new.memberId, new.title, new.routineTaskId, new.createdAt, id = 11L)
        }
        val deleted =
            guide.toResDto(
                listOf(
                    LifeGuideItem(10L, GuideItemKind.SUPPLY, 0, "솔", checked = true, id = 1L),
                    LifeGuideItem(10L, GuideItemKind.STEP, 1, "문지른다", id = 2L),
                    LifeGuideItem(10L, GuideItemKind.STEP, 2, "헹군다", checked = true, id = 3L),
                    LifeGuideItem(10L, GuideItemKind.CHECKLIST, 3, "환기", id = 4L),
                ),
                listOf(LifeGuideSource(10L, 0, "세탁 안내", "LAUNDRY", "지어낸 기관", "https://example.com")),
            )

        val restored = service.restoreGuide(1L, deleted)

        assertEquals(11L, restored.id)
        assertNull(savedGuides.single().routineTaskId)
        assertEquals(guide.createdAt, savedGuides.single().createdAt)
        assertEquals(contents(deleted), contents(restored))
        assertEquals(deleted.sources, restored.sources)
    }

    private fun contents(guide: GuideResDto) =
        listOf(guide.supplies, guide.steps, guide.checklist).map { items -> items.map { it.content to it.checked } }

    private fun saved(call: InvocationOnMock): Any? =
        when (call.method.name) {
            "saveAll" ->
                call.getArgument<Iterable<Any>>(0).map {
                    if (it is LifeGuideItem) {
                        LifeGuideItem(
                            it.guideId,
                            it.kind,
                            it.position,
                            it.content,
                            it.checked,
                            id = 100L + it.position,
                        )
                    } else {
                        it
                    }
                }
            else -> RETURNS_DEFAULTS.answer(call)
        }
}
