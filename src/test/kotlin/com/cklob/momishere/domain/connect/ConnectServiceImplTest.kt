package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberService
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.context.ApplicationEventPublisher
import java.time.Instant
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConnectServiceImplTest {
    private val connectionInviteRepository = mock(ConnectionInviteRepository::class.java)
    private val connectionRepository = mock(ConnectionRepository::class.java)
    private val memberService = mock(MemberService::class.java)
    private val eventPublisher = mock(ApplicationEventPublisher::class.java)
    private val service = ConnectServiceImpl(connectionInviteRepository, connectionRepository, memberService, eventPublisher)

    private fun serviceWithLink(baseUrl: String) =
        ConnectServiceImpl(
            connectionInviteRepository,
            connectionRepository,
            memberService,
            eventPublisher,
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
                        canShareDaily = true,
                        id = 10L,
                    ),
                    Connection(
                        memberLowId = 1L,
                        memberHighId = 3L,
                        relationType = RelationType.SIBLING,
                        canShareDaily = false,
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
                canShareDaily = c.canShareDaily,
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
                canShareDaily = true,
                id = 10L,
            )
        given(connectionRepository.findById(10L)).willReturn(Optional.of(connection))
        given(memberService.findDisplayName(2L)).willReturn("김영희")

        val result = service.updateSharePermission(1L, 10L, UpdateSharePermissionReqDto(canShareDaily = false))

        assertEquals(false, result.canShareDaily)
        assertEquals("김영희", result.displayName)
    }

    @Test
    fun `부모 연결을 끊으면 parentId와 childId를 담은 ConnectionDeletedEvent를 발행한다`() {
        val connection =
            Connection(
                memberLowId = 1L,
                memberHighId = 2L,
                relationType = RelationType.PARENT,
                parentMemberId = 2L,
                canShareDaily = true,
                id = 10L,
            )
        given(connectionRepository.findById(10L)).willReturn(Optional.of(connection))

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
                canShareDaily = true,
                id = 11L,
            )
        given(connectionRepository.findById(11L)).willReturn(Optional.of(connection))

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
}
