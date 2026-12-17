package com.cklob.momishere.domain.connect

import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.context.ApplicationEventPublisher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConnectServiceImplTest {
    private val inviteRepository = mock(ConnectionInviteRepository::class.java)
    private val connectionRepository = mock(ConnectionRepository::class.java)
    private val eventPublisher = mock(ApplicationEventPublisher::class.java)

    private fun service(properties: InviteLinkProperties) =
        ConnectServiceImpl(
            connectionInviteRepository = inviteRepository,
            connectionRepository = connectionRepository,
            eventPublisher = eventPublisher,
            inviteLinkProperties = properties,
        )

    @Test
    fun `초대 발급 시 도메인이 설정돼 있으면 shareUrl을 함께 돌려준다`() {
        given(inviteRepository.existsByCode(anyString())).willReturn(false)
        given(inviteRepository.save(any(ConnectionInvite::class.java))).willAnswer { it.getArgument<ConnectionInvite>(0) }

        val res =
            service(InviteLinkProperties(baseUrl = "https://ummawatda.com"))
                .createInvite(1L, CreateInviteReqDto(RelationType.PARENT))

        assertEquals("https://ummawatda.com/invite/${res.code}", res.shareUrl)
    }

    @Test
    fun `초대 발급 시 도메인이 비어 있으면 shareUrl은 null이다`() {
        given(inviteRepository.existsByCode(anyString())).willReturn(false)
        given(inviteRepository.save(any(ConnectionInvite::class.java))).willAnswer { it.getArgument<ConnectionInvite>(0) }

        val res =
            service(InviteLinkProperties(baseUrl = ""))
                .createInvite(1L, CreateInviteReqDto(RelationType.PARENT))

        assertNull(res.shareUrl)
    }
}
