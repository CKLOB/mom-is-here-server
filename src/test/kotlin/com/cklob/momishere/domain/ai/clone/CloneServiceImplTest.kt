package com.cklob.momishere.domain.ai.clone

import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionDeletedEvent
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.global.ai.AiServiceClient
import org.mockito.BDDMockito.given
import org.mockito.Mockito.anyCollection
import org.mockito.Mockito.anyList
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.Test

class CloneServiceImplTest {
    private val parentCloneRepository = mock(ParentCloneRepository::class.java)
    private val cloneInterviewAnswerRepository = mock(CloneInterviewAnswerRepository::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val consentService = mock(ConsentService::class.java)
    private val aiServiceClient = mock(AiServiceClient::class.java)
    private val transactionTemplate = mock(TransactionTemplate::class.java)
    private val service =
        CloneServiceImpl(
            parentCloneRepository = parentCloneRepository,
            cloneInterviewAnswerRepository = cloneInterviewAnswerRepository,
            connectService = connectService,
            consentService = consentService,
            aiServiceClient = aiServiceClient,
            transactionTemplate = transactionTemplate,
        )

    @Test
    fun `연결 끊기 시 해당 부모-자녀 쌍의 클론과 인터뷰 답변만 삭제하고 다른 자녀 클론은 건드리지 않는다`() {
        val targetClone =
            ParentClone(
                childId = 10L,
                parentId = 20L,
                parentLabel = ParentLabel.MOM,
                status = CloneStatus.ACTIVE,
                id = 100L,
            )
        val releasedClone =
            ParentClone(
                childId = 10L,
                parentId = 20L,
                parentLabel = ParentLabel.MOM,
                status = CloneStatus.RELEASED,
                id = 101L,
            )
        val otherChildClone =
            ParentClone(
                childId = 30L,
                parentId = 20L,
                parentLabel = ParentLabel.MOM,
                status = CloneStatus.ACTIVE,
                id = 200L,
            )
        given(parentCloneRepository.findAllByChildIdAndParentId(10L, 20L)).willReturn(listOf(targetClone, releasedClone))
        given(parentCloneRepository.findAllByChildIdAndParentId(30L, 20L)).willReturn(listOf(otherChildClone))

        service.onConnectionDeleted(
            ConnectionDeletedEvent(
                memberLowId = 10L,
                memberHighId = 20L,
                parentId = 20L,
                childId = 10L,
            ),
        )

        verify(cloneInterviewAnswerRepository).deleteAllByCloneIdIn(listOf(100L, 101L))
        verify(parentCloneRepository).deleteAll(listOf(targetClone, releasedClone))
        verify(parentCloneRepository, never()).findAllByChildIdAndParentId(30L, 20L)
    }

    @Test
    fun `parentId와 childId가 없는 ConnectionDeletedEvent에서도 두 회원 쌍의 클론을 삭제한다`() {
        val targetClone =
            ParentClone(
                childId = 10L,
                parentId = 20L,
                parentLabel = ParentLabel.DAD,
                status = CloneStatus.INTERVIEWING,
                id = 105L,
            )
        given(parentCloneRepository.findAllByChildIdInAndParentIdIn(listOf(10L, 20L), listOf(10L, 20L)))
            .willReturn(listOf(targetClone))

        service.onConnectionDeleted(ConnectionDeletedEvent(memberLowId = 10L, memberHighId = 20L))

        verify(cloneInterviewAnswerRepository).deleteAllByCloneIdIn(listOf(105L))
        verify(parentCloneRepository).deleteAll(listOf(targetClone))
    }

    @Test
    fun `연결 끊기 시 해당 쌍의 클론이 없으면 삭제를 호출하지 않는다`() {
        given(parentCloneRepository.findAllByChildIdAndParentId(10L, 20L)).willReturn(emptyList())

        service.onConnectionDeleted(
            ConnectionDeletedEvent(
                memberLowId = 10L,
                memberHighId = 20L,
                parentId = 20L,
                childId = 10L,
            ),
        )

        verify(cloneInterviewAnswerRepository, never()).deleteAllByCloneIdIn(anyCollection())
        verify(parentCloneRepository, never()).deleteAll(anyList())
    }

    @Test
    fun `회원 탈퇴 시 본인이 자녀나 부모로 참여한 클론과 인터뷰 답변을 모두 삭제한다`() {
        val asChild = ParentClone(childId = 10L, parentId = 20L, parentLabel = ParentLabel.MOM, id = 1L)
        val asParent = ParentClone(childId = 30L, parentId = 10L, parentLabel = ParentLabel.DAD, id = 2L)
        given(parentCloneRepository.findAllByChildIdOrParentIdOrderByIdDesc(10L, 10L)).willReturn(listOf(asParent, asChild))

        service.onMemberWithdrawn(MemberWithdrawnEvent(memberId = 10L))

        verify(cloneInterviewAnswerRepository).deleteAllByCloneIdIn(listOf(2L, 1L))
        verify(parentCloneRepository).deleteAll(listOf(asParent, asChild))
    }
}
