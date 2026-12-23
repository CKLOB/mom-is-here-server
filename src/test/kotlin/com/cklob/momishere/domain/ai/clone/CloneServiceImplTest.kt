package com.cklob.momishere.domain.ai.clone

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionDeletedEvent
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.Platform
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.ProfileDraft
import com.cklob.momishere.global.ai.client.models.ProfileItem
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.transactionalProxy
import org.mockito.BDDMockito.given
import org.mockito.Mockito.anyCollection
import org.mockito.Mockito.anyList
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.transaction.support.TransactionTemplate
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals

class CloneServiceImplTest {
    private val parentCloneRepository = mock(ParentCloneRepository::class.java)
    private val cloneInterviewAnswerRepository = mock(CloneInterviewAnswerRepository::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val consentService = mock(ConsentService::class.java)
    private val aiServiceClient = mock(AiServiceClient::class.java)
    private val transactionTemplate = mock(TransactionTemplate::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val memberService = mock(MemberService::class.java)
    private val service =
        CloneServiceImpl(
            parentCloneRepository = parentCloneRepository,
            cloneInterviewAnswerRepository = cloneInterviewAnswerRepository,
            connectService = connectService,
            consentService = consentService,
            aiServiceClient = aiServiceClient,
            transactionTemplate = transactionTemplate,
            notificationService = notificationService,
            memberService = memberService,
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

    @Test
    fun `프로필 초안은 AI 호출 뒤 읽기 전용이 아닌 트랜잭션에서 저장한다`() {
        val transactionManager = InMemoryTransactionManager()
        val clone =
            ParentClone(childId = 10L, parentId = 20L, parentLabel = ParentLabel.MOM, status = CloneStatus.INTERVIEWING, id = 1L)
        val loadStates = mutableListOf<TxState>()
        val aiCallStates = mutableListOf<TxState>()
        val draft =
            ProfileDraft(
                lifestyleTips = listOf(ProfileItem(text = "수건은 따로 빤다", quotes = listOf("수건은 따로"))),
                advice = emptyList(),
                expressionTraits = emptyList(),
            )
        val aiServiceClient =
            mock(AiServiceClient::class.java) {
                aiCallStates += currentTxState()
                draft
            }
        given(parentCloneRepository.findById(1L)).willReturn(Optional.of(clone))
        given(parentCloneRepository.findLockedById(1L)).willAnswer {
            loadStates += currentTxState()
            clone
        }
        given(cloneInterviewAnswerRepository.findAllByCloneIdOrderByQuestionNoAsc(1L))
            .willReturn(listOf(CloneInterviewAnswer(cloneId = 1L, questionNo = 1, question = "질문", answer = "수건은 따로 빨아")))
        val proxied =
            transactionalProxy<CloneService>(
                CloneServiceImpl(
                    parentCloneRepository = parentCloneRepository,
                    cloneInterviewAnswerRepository = cloneInterviewAnswerRepository,
                    connectService = connectService,
                    consentService = consentService,
                    aiServiceClient = aiServiceClient,
                    transactionTemplate = TransactionTemplate(transactionManager),
                    notificationService = notificationService,
                    memberService = memberService,
                ),
                transactionManager,
            )

        proxied.generateProfile(CloneTargetReqDto(memberId = 20L, cloneId = 1L))

        // 마지막 조회로 얻은 엔티티를 변경 감지로 저장하므로, 그 조회가 쓰기 트랜잭션 안이어야 한다.
        assertEquals(TxState.WRITABLE, loadStates.last())
        assertEquals(listOf(TxState.NONE), aiCallStates)
        assertEquals(CloneStatus.REVIEWING, clone.status)
        assertEquals(1, clone.draftProfile.size)
    }

    @Test
    fun `클론 요청은 부모에게, 승인은 자녀에게 알리고 푸시는 커밋 뒤에 보낸다`() {
        val transactionManager = InMemoryTransactionManager()
        val clone =
            ParentClone(
                childId = 10L,
                parentId = 20L,
                parentLabel = ParentLabel.MOM,
                status = CloneStatus.REVIEWING,
                draftProfile = listOf(CloneProfileItem(1, ProfileCategory.EXPRESSION, "걱정", "밥은 묵었나", 8)),
                id = 1L,
            )
        val calls = mutableListOf<Triple<String, Any?, TxState>>()
        val notifications =
            mock(NotificationService::class.java) {
                val target = if (it.method.name == "saveNotice") it.arguments[0] else null
                calls += Triple(it.method.name, target, currentTxState())
                if (it.method.name == "saveNotice") PushMessage(mapOf("t" to Platform.IOS), "엄빠", "알림", emptyMap()) else null
            }
        val clones =
            mock(ParentCloneRepository::class.java) {
                when (it.method.name) {
                    "save" -> clone
                    "findLockedById" -> clone
                    "findAllByChildIdAndParentId" -> listOf(clone)
                    "existsByChildIdAndParentIdAndStatusNot" -> false
                    else -> null
                }
            }
        given(connectService.listConnections(10L)).willReturn(
            listOf(
                ConnectionResDto(
                    id = 5L,
                    counterpartMemberId = 20L,
                    relationType = RelationType.PARENT,
                    canShareDaily = true,
                    parentMemberId = 20L,
                ),
            ),
        )
        listOf(10L, 20L).forEach { given(memberService.findLanguage(it)).willReturn(MemberLanguage.KO) }
        val proxied =
            transactionalProxy<CloneService>(
                CloneServiceImpl(
                    parentCloneRepository = clones,
                    cloneInterviewAnswerRepository = cloneInterviewAnswerRepository,
                    connectService = connectService,
                    consentService = consentService,
                    aiServiceClient = aiServiceClient,
                    transactionTemplate = TransactionTemplate(transactionManager),
                    notificationService = notifications,
                    memberService = memberService,
                ),
                transactionManager,
            )

        proxied.request(RequestCloneReqDto(childId = 10L, connectionId = 5L, parentLabel = ParentLabel.MOM))
        proxied.approve(ApproveProfileReqDto(memberId = 20L, cloneId = 1L, itemIds = listOf(1)))

        assertEquals(
            listOf(
                Triple("saveNotice", 20L, TxState.WRITABLE),
                Triple("sendPush", null, TxState.NONE),
                Triple("saveNotice", 10L, TxState.WRITABLE),
                Triple("sendPush", null, TxState.NONE),
            ),
            calls.toList(),
        )
        assertEquals(CloneStatus.ACTIVE, clone.status)
    }
}
