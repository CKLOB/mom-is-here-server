package com.cklob.momishere.domain.knowhow.guide

import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GuideServiceImplTest {
    private val guides = mock(LifeGuideRepository::class.java)
    private val service =
        GuideServiceImpl(
            lifeGuideRepository = guides,
            lifeGuideItemRepository = mock(LifeGuideItemRepository::class.java),
            lifeGuideSourceRepository = mock(LifeGuideSourceRepository::class.java),
            routineService = mock(RoutineService::class.java),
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
}
