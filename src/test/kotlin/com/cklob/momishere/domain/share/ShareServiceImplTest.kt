package com.cklob.momishere.domain.share

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionDeletedEvent
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ShareServiceImplTest {
    private val sharedPostRepository = mock(SharedPostRepository::class.java)
    private val sharedPostTargetRepository = mock(SharedPostTargetRepository::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val memberService = mock(MemberService::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val service =
        ShareServiceImpl(
            sharedPostRepository,
            sharedPostTargetRepository,
            connectService,
            memberService,
            notificationService,
            TransactionTemplate(InMemoryTransactionManager()),
        )

    @Test
    fun `소식을 올리면 고른 사람에게만 받는 사람의 언어로 알린다`() {
        given(connectService.listConnections(1L)).willReturn(listOf(connection(2L, "김영희"), connection(3L, "철수"), connection(4L, "영수")))
        given(sharedPostRepository.save(any(SharedPost::class.java)))
            .willReturn(SharedPost(authorMemberId = 1L, caption = "오늘 저녁", id = 10L))
        given(sharedPostTargetRepository.saveAll(anyList())).willReturn(listOf(target(10L, 2L), target(10L, 3L)))
        given(memberService.findDisplayName(1L)).willReturn("민지")
        given(memberService.findLanguage(2L)).willReturn(MemberLanguage.KO)
        given(memberService.findLanguage(3L)).willReturn(MemberLanguage.EN)

        service.createPost(1L, CreatePostReqDto(caption = "오늘 저녁", targetMemberIds = listOf(2L, 3L)))

        verify(notificationService).saveNotice(2L, "엄빠", "민지님이 새 소식을 올렸어요.", NotificationKind.FAMILY, "/family")
        verify(notificationService).saveNotice(3L, "Mom Is Here", "민지 shared an update.", NotificationKind.FAMILY, "/family")
        verifyNoMoreInteractions(notificationService)
    }

    @Test
    fun `내가 올린 글 목록은 조회 순서대로 글마다 자기 공개 대상과 사진 여부를 내려준다`() {
        given(memberService.findDisplayName(1L)).willReturn("민지")
        given(sharedPostRepository.findSummariesByAuthorMemberId(1L))
            .willReturn(listOf(summary(11L, authorMemberId = 1L, hasImage = true), summary(10L, authorMemberId = 1L)))
        given(sharedPostTargetRepository.findAllByPostIdIn(listOf(11L, 10L)))
            .willReturn(listOf(target(10L, 2L), target(11L, 3L), target(10L, 4L)))

        val posts = service.listSent(1L)

        assertEquals(
            listOf(
                SharedPostResDto(11L, 1L, "글 11", hasImage = true, listOf(3L), CREATED_AT, "민지"),
                SharedPostResDto(10L, 1L, "글 10", hasImage = false, listOf(2L, 4L), CREATED_AT, "민지"),
            ),
            posts,
        )
    }

    @Test
    fun `올린 글이 없으면 공개 대상을 조회하지 않는다`() {
        given(sharedPostRepository.findSummariesByAuthorMemberId(1L)).willReturn(emptyList())

        assertEquals(emptyList(), service.listSent(1L))

        verify(sharedPostTargetRepository, never()).findAllByPostIdIn(anyList())
    }

    @Test
    fun `나에게 공유된 글 목록은 공유 중인 작성자의 글만 내려주고 공유를 껐거나 끊긴 상대 글은 제외한다`() {
        given(sharedPostTargetRepository.findAllByTargetMemberId(1L))
            .willReturn(listOf(target(10L, 1L), target(11L, 1L), target(12L, 1L), target(10L, 1L)))
        given(connectService.listConnections(1L))
            .willReturn(listOf(connection(2L, "김영희"), connection(4L, "공유 끔", canShareDaily = false)))
        given(sharedPostRepository.findSummariesByIdIn(listOf(10L, 11L, 12L)))
            .willReturn(
                listOf(
                    summary(10L, authorMemberId = 2L, hasImage = true),
                    summary(11L, authorMemberId = 3L),
                    summary(12L, authorMemberId = 4L),
                ),
            )
        given(sharedPostTargetRepository.findAllByPostIdIn(listOf(10L)))
            .willReturn(listOf(target(10L, 1L), target(10L, 5L)))

        val posts = service.listReceived(1L)

        assertEquals(
            listOf(SharedPostResDto(10L, 2L, "글 10", hasImage = true, listOf(1L, 5L), CREATED_AT, "김영희")),
            posts,
        )
    }

    @Test
    fun `공유받은 글이 없으면 글과 공개 대상을 조회하지 않는다`() {
        given(sharedPostTargetRepository.findAllByTargetMemberId(1L)).willReturn(emptyList())

        assertEquals(emptyList(), service.listReceived(1L))

        verify(sharedPostRepository, never()).findSummariesByIdIn(anyList())
        verify(sharedPostTargetRepository, never()).findAllByPostIdIn(anyList())
    }

    @Test
    fun `공유 글 단건 조회 시 연결된 작성자의 표시 이름을 내려준다`() {
        given(connectService.listConnections(1L)).willReturn(listOf(connection(2L, "김영희")))
        given(sharedPostRepository.findSummariesByIdIn(listOf(10L)))
            .willReturn(listOf(summary(10L, authorMemberId = 2L, hasImage = true)))
        given(sharedPostTargetRepository.findAllByPostId(10L)).willReturn(listOf(target(10L, 1L)))

        val post = service.getPost(1L, 10L)

        assertEquals(SharedPostResDto(10L, 2L, "글 10", hasImage = true, listOf(1L), CREATED_AT, "김영희"), post)
    }

    @Test
    fun `공개 대상을 바꾸면 사진 여부와 새 공개 대상을 내려준다`() {
        val newTargets = listOf(target(10L, 3L))
        given(connectService.listConnections(1L)).willReturn(listOf(connection(3L, "김영희")))
        given(sharedPostRepository.findSummariesByIdIn(listOf(10L)))
            .willReturn(listOf(summary(10L, authorMemberId = 1L, hasImage = true)))
        given(sharedPostTargetRepository.saveAll(anyList<SharedPostTarget>())).willReturn(newTargets)

        val post = service.updateTargets(1L, 10L, UpdateTargetsReqDto(listOf(3L)))

        verify(sharedPostTargetRepository).deleteAllByPostId(10L)
        assertEquals(SharedPostResDto(10L, 1L, "글 10", hasImage = true, listOf(3L), CREATED_AT), post)
    }

    @Test
    fun `남의 글은 공개 대상을 바꿀 수 없다`() {
        given(sharedPostRepository.findSummariesByIdIn(listOf(10L))).willReturn(listOf(summary(10L, authorMemberId = 2L)))

        val exception =
            assertFailsWith<ExpectedException> { service.updateTargets(1L, 10L, UpdateTargetsReqDto(listOf(3L))) }

        assertEquals(HttpStatus.FORBIDDEN, exception.status)
    }

    @Test
    fun `연결을 끊으면 두 사람 사이의 공개 대상만 지운다`() {
        val between = target(10L, 2L)
        given(sharedPostTargetRepository.findAllByTargetMemberIdIn(listOf(1L, 2L)))
            .willReturn(listOf(between, target(30L, 2L)))
        given(sharedPostRepository.findSummariesByIdIn(listOf(10L, 30L)))
            .willReturn(listOf(summary(10L, authorMemberId = 1L), summary(30L, authorMemberId = 3L)))

        service.onConnectionDeleted(ConnectionDeletedEvent(1L, 2L))

        verify(sharedPostTargetRepository).deleteAll(listOf(between))
    }

    @Test
    fun `연결을 끊을 때 공개 대상이 없으면 글을 조회하지 않는다`() {
        given(sharedPostTargetRepository.findAllByTargetMemberIdIn(listOf(1L, 2L))).willReturn(emptyList())

        service.onConnectionDeleted(ConnectionDeletedEvent(1L, 2L))

        verify(sharedPostRepository, never()).findSummariesByIdIn(anyList())
    }

    private fun summary(
        id: Long,
        authorMemberId: Long,
        hasImage: Boolean = false,
    ) = SharedPostSummary(id, authorMemberId, caption = "글 $id", hasImage = hasImage, createdAt = CREATED_AT)

    private fun target(
        postId: Long,
        targetMemberId: Long,
    ) = SharedPostTarget(postId = postId, targetMemberId = targetMemberId)

    private fun connection(
        counterpartMemberId: Long,
        displayName: String,
        canShareDaily: Boolean = true,
    ) = ConnectionResDto(
        id = counterpartMemberId,
        counterpartMemberId = counterpartMemberId,
        relationType = RelationType.PARENT,
        canShareDaily = canShareDaily,
        parentMemberId = counterpartMemberId,
        displayName = displayName,
    )

    private companion object {
        val CREATED_AT: Instant = Instant.parse("2026-12-01T00:00:00Z")
    }
}
