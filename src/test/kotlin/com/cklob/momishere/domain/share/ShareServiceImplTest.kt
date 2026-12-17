package com.cklob.momishere.domain.share

import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals

class ShareServiceImplTest {
    private val sharedPostRepository = mock(SharedPostRepository::class.java)
    private val sharedPostTargetRepository = mock(SharedPostTargetRepository::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val memberService = mock(MemberService::class.java)
    private val service = ShareServiceImpl(sharedPostRepository, sharedPostTargetRepository, connectService, memberService)

    @Test
    fun `내가 올린 글 목록에 내 표시 이름을 내려준다`() {
        given(memberService.findDisplayName(1L)).willReturn("민지")
        given(sharedPostRepository.findAllByAuthorMemberId(1L))
            .willReturn(listOf(SharedPost(authorMemberId = 1L, caption = "저녁 먹었어요", id = 10L)))
        given(sharedPostTargetRepository.findAllByPostId(10L))
            .willReturn(listOf(SharedPostTarget(postId = 10L, targetMemberId = 2L)))

        val posts = service.listSent(1L)

        assertEquals(1, posts.size)
        assertEquals("민지", posts[0].displayName)
    }

    @Test
    fun `나에게 공유된 글 목록에 연결된 작성자의 표시 이름을 내려주고 끊긴 상대 글은 제외한다`() {
        given(sharedPostTargetRepository.findAllByTargetMemberId(1L))
            .willReturn(
                listOf(
                    SharedPostTarget(postId = 10L, targetMemberId = 1L),
                    SharedPostTarget(postId = 11L, targetMemberId = 1L),
                ),
            )
        given(connectService.listConnections(1L))
            .willReturn(
                listOf(
                    ConnectionResDto(
                        id = 1L,
                        counterpartMemberId = 2L,
                        relationType = RelationType.PARENT,
                        canShareDaily = true,
                        parentMemberId = 2L,
                        displayName = "김영희",
                    ),
                ),
            )
        given(sharedPostRepository.findAllById(listOf(10L, 11L)))
            .willReturn(
                listOf(
                    SharedPost(authorMemberId = 2L, caption = "오늘 반찬", id = 10L),
                    SharedPost(authorMemberId = 3L, caption = "끊긴 상대 글", id = 11L),
                ),
            )
        given(sharedPostTargetRepository.findAllByPostId(10L))
            .willReturn(listOf(SharedPostTarget(postId = 10L, targetMemberId = 1L)))

        val posts = service.listReceived(1L)

        assertEquals(1, posts.size)
        assertEquals(10L, posts[0].id)
        assertEquals("김영희", posts[0].displayName)
    }

    @Test
    fun `공유 글 단건 조회 시 연결된 작성자의 표시 이름을 내려준다`() {
        given(connectService.listConnections(1L))
            .willReturn(
                listOf(
                    ConnectionResDto(
                        id = 1L,
                        counterpartMemberId = 2L,
                        relationType = RelationType.PARENT,
                        canShareDaily = true,
                        parentMemberId = 2L,
                        displayName = "김영희",
                    ),
                ),
            )
        given(sharedPostRepository.findById(10L))
            .willReturn(Optional.of(SharedPost(authorMemberId = 2L, caption = "오늘 반찬", id = 10L)))
        given(sharedPostTargetRepository.findAllByPostId(10L))
            .willReturn(listOf(SharedPostTarget(postId = 10L, targetMemberId = 1L)))

        val post = service.getPost(1L, 10L)

        assertEquals("김영희", post.displayName)
    }
}
