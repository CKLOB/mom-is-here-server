package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.Platform
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ConnectServiceImplTest {
    private val connectionInviteRepository = mock(ConnectionInviteRepository::class.java)
    private val connectionRepository = mock(ConnectionRepository::class.java)
    private val memberService =
        mock(MemberService::class.java).apply { given(findLanguage(anyLong())).willReturn(MemberLanguage.KO) }
    private val notificationService = mock(NotificationService::class.java)
    private val transactionTemplate = TransactionTemplate(InMemoryTransactionManager())
    private val eventPublisher = mock(ApplicationEventPublisher::class.java)
    private val service =
        ConnectServiceImpl(
            connectionInviteRepository,
            connectionRepository,
            memberService,
            eventPublisher,
            notificationService,
            transactionTemplate,
        )

    private fun serviceWithLink(baseUrl: String) =
        ConnectServiceImpl(
            connectionInviteRepository,
            connectionRepository,
            memberService,
            eventPublisher,
            notificationService,
            transactionTemplate,
            InviteLinkProperties(baseUrl = baseUrl),
        )

    @Test
    fun `초대 발급 시 도메인이 설정돼 있으면 shareUrl을 함께 돌려준다`() {
        given(connectionInviteRepository.existsByCode(anyString())).willReturn(false)
        given(connectionInviteRepository.save(any(ConnectionInvite::class.java))).willAnswer { it.getArgument<ConnectionInvite>(0) }

        val res = serviceWithLink("https://ummawatda.com").createInvite(1L, CreateInviteReqDto(RelationType.PARENT))

        assertEquals("https://ummawatda.com/invite/${res.code}", res.shareUrl)
    }

    @Test
    fun `초대 발급 시 도메인이 비어 있으면 shareUrl은 null이다`() {
        given(connectionInviteRepository.existsByCode(anyString())).willReturn(false)
        given(connectionInviteRepository.save(any(ConnectionInvite::class.java))).willAnswer { it.getArgument<ConnectionInvite>(0) }

        val res = serviceWithLink("").createInvite(1L, CreateInviteReqDto(RelationType.PARENT))

        assertNull(res.shareUrl)
    }

    @Test
    fun `연결 목록 조회 시 연결된 상대의 표시 이름을 함께 내려준다`() {
        given(connectionRepository.findAllByMemberLowIdOrMemberHighId(1L, 1L))
            .willReturn(
                listOf(
                    Connection(
                        memberLowId = 1L,
                        memberHighId = 2L,
                        relationType = RelationType.PARENT,
                        parentMemberId = 2L,
                        id = 10L,
                    ),
                    Connection(
                        memberLowId = 1L,
                        memberHighId = 3L,
                        relationType = RelationType.SIBLING,
                        id = 11L,
                    ),
                ),
            )
        given(memberService.findDisplayNames(listOf(2L, 3L))).willReturn(mapOf(2L to "김영희", 3L to "김철수"))

        val result = service.listConnections(1L)

        assertEquals(2, result.size)
        assertEquals("김영희", result[0].displayName)
        assertEquals("김철수", result[1].displayName)
    }

    @Test
    fun `초대 수락 응답에 상대의 표시 이름이 포함된다`() {
        val invite =
            ConnectionInvite(
                inviterId = 1L,
                code = "ABCD1234",
                relationType = RelationType.PARENT,
                expiresAt = Instant.now().plusSeconds(3600),
                id = 5L,
            )
        given(connectionInviteRepository.findByCode("ABCD1234")).willReturn(invite)
        given(connectionRepository.findByMemberLowIdAndMemberHighId(1L, 2L)).willReturn(null)
        given(connectionRepository.save(any(Connection::class.java))).willAnswer {
            val c = it.getArgument<Connection>(0)
            Connection(
                memberLowId = c.memberLowId,
                memberHighId = c.memberHighId,
                relationType = c.relationType,
                parentMemberId = c.parentMemberId,
                id = 10L,
            )
        }
        given(memberService.findDisplayName(1L)).willReturn("민지")

        val result = service.acceptInvite(2L, "ABCD1234")

        assertEquals(1L, result.counterpartMemberId)
        assertEquals("민지", result.displayName)
    }

    @Test
    fun `공유 권한을 꺼도 연결이 유지되면 상대의 표시 이름을 내려준다`() {
        val connection =
            Connection(
                memberLowId = 1L,
                memberHighId = 2L,
                relationType = RelationType.PARENT,
                parentMemberId = 2L,
                id = 10L,
            )
        given(connectionRepository.findLockedById(10L)).willReturn(connection)
        given(memberService.findDisplayName(2L)).willReturn("김영희")

        val result = service.updateSharePermission(1L, 10L, UpdateSharePermissionReqDto(canShareDaily = false))

        assertEquals(false, result.canShareDaily)
        assertEquals("김영희", result.displayName)
    }

    @Test
    fun `공유 허용은 바꾼 사람의 값만 바뀌고 상대 값은 그대로다`() {
        val connection = Connection(memberLowId = 1L, memberHighId = 2L, relationType = RelationType.SIBLING, id = 10L)
        given(connectionRepository.findLockedById(10L)).willReturn(connection)
        given(connectionRepository.findAllByMemberLowIdOrMemberHighId(anyLong(), anyLong())).willReturn(listOf(connection))

        // (내가 상대에게 공유하는지, 상대가 나에게 공유하는지)
        fun values(memberId: Long) = service.listConnections(memberId).single().let { it.canShareDaily to it.counterpartSharesDaily }

        fun update(
            memberId: Long,
            share: Boolean,
        ) = service.updateSharePermission(memberId, 10L, UpdateSharePermissionReqDto(canShareDaily = share)).canShareDaily

        assertEquals(false, update(1L, share = false))
        assertEquals(false to true, values(1L))
        assertEquals(true to false, values(2L))

        assertEquals(true, update(2L, share = true))
        assertEquals(false to true, values(1L))

        assertEquals(false, update(2L, share = false))
        assertEquals(true, update(1L, share = true))
        assertEquals(true to false, values(1L))
        assertEquals(false to true, values(2L))
    }

    @Test
    fun `나누기 전 칼럼에는 두 사람이 모두 켰을 때만 켜진 값을 남긴다`() {
        val connection = Connection(memberLowId = 1L, memberHighId = 2L, relationType = RelationType.SIBLING, id = 10L)

        connection.changeSharesDaily(2L, false)
        assertEquals(false, connection.canShareDaily)
        connection.changeSharesDaily(1L, true)
        assertEquals(false, connection.canShareDaily)
        connection.changeSharesDaily(2L, true)
        assertEquals(true, connection.canShareDaily)
    }

    @Test
    fun `남의 연결은 공유 허용을 바꿀 수 없다`() {
        val connection = Connection(memberLowId = 1L, memberHighId = 2L, relationType = RelationType.SIBLING, id = 10L)
        given(connectionRepository.findLockedById(10L)).willReturn(connection)

        val e =
            assertFailsWith<ExpectedException> {
                service.updateSharePermission(3L, 10L, UpdateSharePermissionReqDto(canShareDaily = false))
            }

        assertEquals(HttpStatus.FORBIDDEN, e.status)
        assertEquals(true to true, connection.sharesDaily(1L) to connection.sharesDaily(2L))
    }

    @Test
    fun `부모 연결을 끊으면 parentId와 childId를 담은 ConnectionDeletedEvent를 발행한다`() {
        val connection =
            Connection(
                memberLowId = 1L,
                memberHighId = 2L,
                relationType = RelationType.PARENT,
                parentMemberId = 2L,
                id = 10L,
            )
        given(connectionRepository.findLockedById(10L)).willReturn(connection)

        service.disconnect(memberId = 2L, connectionId = 10L)

        verify(connectionRepository).delete(connection)
        verify(eventPublisher).publishEvent(
            ConnectionDeletedEvent(
                memberLowId = 1L,
                memberHighId = 2L,
                parentId = 2L,
                childId = 1L,
            ),
        )
    }

    @Test
    fun `부모 관계가 아닌 연결을 끊으면 parentId와 childId는 null로 발행한다`() {
        val connection =
            Connection(
                memberLowId = 1L,
                memberHighId = 3L,
                relationType = RelationType.SIBLING,
                parentMemberId = null,
                id = 11L,
            )
        given(connectionRepository.findLockedById(11L)).willReturn(connection)

        service.disconnect(memberId = 1L, connectionId = 11L)

        verify(connectionRepository).delete(connection)
        verify(eventPublisher).publishEvent(
            ConnectionDeletedEvent(
                memberLowId = 1L,
                memberHighId = 3L,
                parentId = null,
                childId = null,
            ),
        )
    }

    @Test
    fun `이미 다른 관계로 연결된 사람의 초대는 거절되고 초대는 쓰이지 않는다`() {
        val invite = pendingInvite(RelationType.PARENT)
        given(connectionInviteRepository.findByCode("ABCD1234")).willReturn(invite)
        given(connectionRepository.findByMemberLowIdAndMemberHighId(1L, 2L))
            .willReturn(Connection(memberLowId = 1L, memberHighId = 2L, relationType = RelationType.FRIEND, id = 10L))

        val e = assertFailsWith<ExpectedException> { service.acceptInvite(2L, "ABCD1234") }

        assertEquals(HttpStatus.CONFLICT, e.status)
        assertEquals(InviteStatus.PENDING, invite.status)
    }

    @Test
    fun `수락·거절·연결 끊기는 상대에게 알리고 푸시는 커밋 뒤에 보낸다`() {
        val calls = mutableListOf<Triple<String, Any?, TxState>>()
        val bodies = mutableListOf<Any?>()
        val notifications =
            mock(NotificationService::class.java) {
                val saving = it.method.name == "saveNotice"
                calls += Triple(it.method.name, if (saving) it.arguments[0] else null, currentTxState())
                if (saving) {
                    assertEquals(NotificationKind.FAMILY, it.arguments[3])
                    assertEquals("/family", it.arguments[4])
                    bodies += it.arguments[2]
                }
                if (saving) PushMessage(mapOf("t" to Platform.IOS), "엄빠", "알림", emptyMap()) else null
            }
        val transactionManager = InMemoryTransactionManager()
        val proxied =
            transactionalProxy<ConnectService>(
                ConnectServiceImpl(
                    connectionInviteRepository,
                    connectionRepository,
                    memberService,
                    eventPublisher,
                    notifications,
                    TransactionTemplate(transactionManager),
                ),
                transactionManager,
            )
        val connection = Connection(memberLowId = 1L, memberHighId = 2L, relationType = RelationType.FRIEND, id = 10L)
        given(connectionInviteRepository.findByCode("ABCD1234"))
            .willReturn(pendingInvite(RelationType.FRIEND), pendingInvite(RelationType.FRIEND))
        given(connectionRepository.findByMemberLowIdAndMemberHighId(1L, 2L)).willReturn(connection)
        given(connectionRepository.findLockedById(10L)).willReturn(connection)
        given(memberService.findDisplayName(2L)).willReturn("민지")

        proxied.acceptInvite(2L, "ABCD1234")
        proxied.rejectInvite(2L, "ABCD1234")
        proxied.disconnect(2L, 10L)

        val each = listOf(Triple("saveNotice", 1L as Any?, TxState.WRITABLE), Triple("sendPush", null, TxState.NONE))
        assertEquals(each + each + each, calls.toList())
        assertEquals(
            listOf<Any?>(
                "민지님이 초대를 수락했어요. 이제 연결됐어요.",
                "민지님이 초대를 거절했어요. 필요하면 새 초대 링크를 보내 주세요.",
                "민지님과 연결이 끊겼어요.",
            ),
            bodies,
        )
    }

    private fun pendingInvite(relationType: RelationType) =
        ConnectionInvite(
            inviterId = 1L,
            code = "ABCD1234",
            relationType = relationType,
            expiresAt = Instant.now().plusSeconds(3600),
            id = 5L,
        )
}
