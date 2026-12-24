package com.cklob.momishere.domain.share

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionDeletedEvent
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.knowhow.tip.TipProperties
import com.cklob.momishere.domain.notification.NotificationKind
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ShareServiceImplTest {
    private val sharedPostRepository = mock(SharedPostRepository::class.java)
    private val sharedPostTargetRepository = mock(SharedPostTargetRepository::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val memberService = mock(MemberService::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val sharedPostReportRepository = mock(SharedPostReportRepository::class.java)
    private val transactionManager = InMemoryTransactionManager()
    private val service =
        ShareServiceImpl(
            sharedPostRepository,
            sharedPostTargetRepository,
            connectService,
            memberService,
            notificationService,
            TransactionTemplate(transactionManager),
            sharedPostReportRepository,
            TipProperties(operatorMemberIds = setOf(100L)),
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
    fun `부른 쪽 트랜잭션이 되돌아가면 소식 푸시를 보내지 않고 커밋하면 그 뒤에 보낸다`() {
        given(connectService.listConnections(1L)).willReturn(listOf(connection(2L, "김영희")))
        given(sharedPostRepository.save(any(SharedPost::class.java)))
            .willReturn(SharedPost(authorMemberId = 1L, caption = "오늘 저녁", id = 10L))
        given(sharedPostTargetRepository.saveAll(anyList())).willReturn(listOf(target(10L, 2L)))
        given(memberService.findDisplayName(1L)).willReturn("민지")
        given(memberService.findLanguage(2L)).willReturn(MemberLanguage.KO)
        val push = PushMessage(emptyMap(), "엄빠", "본문", emptyMap())
        given(notificationService.saveNotice(2L, "엄빠", "민지님이 새 소식을 올렸어요.", NotificationKind.FAMILY, "/family")).willReturn(push)
        val proxied = transactionalProxy<ShareService>(service, transactionManager)
        val caller = TransactionTemplate(transactionManager)
        val reqDto = CreatePostReqDto(caption = "오늘 저녁", targetMemberIds = listOf(2L))

        assertFailsWith<IllegalStateException> {
            caller.execute {
                proxied.createPost(1L, reqDto)
                error("boom")
            }
        }
        caller.execute {
            proxied.createPost(1L, reqDto)
            Thread.sleep(50)
            verify(notificationService, never()).sendPush(push)
        }

        verify(notificationService, timeout(5_000)).sendPush(push)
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
            .willReturn(listOf(connection(2L, "김영희", canShareDaily = false), connection(4L, "공유 끔", counterpartSharesDaily = false)))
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
    fun `내 공유를 꺼도 상대 소식은 보이고 상대가 끄면 보이지 않는다`() {
        receivedPost(connection(2L, "김영희", canShareDaily = false))
        assertEquals(10L, service.getPost(1L, 10L).id)

        receivedPost(connection(2L, "김영희", counterpartSharesDaily = false))
        assertEquals(HttpStatus.NOT_FOUND, failedStatus { service.getPost(1L, 10L) })
        assertEquals(HttpStatus.NOT_FOUND, failedStatus { service.getImage(1L, 10L) })
    }

    @Test
    fun `내 공유를 끈 상대에게는 올릴 수 없고 상대가 끈 것은 상관없다`() {
        given(sharedPostRepository.save(any(SharedPost::class.java))).willReturn(SharedPost(authorMemberId = 1L, caption = "글", id = 10L))
        given(sharedPostTargetRepository.saveAll(anyList())).willReturn(listOf(target(10L, 2L)))
        given(memberService.findLanguage(2L)).willReturn(MemberLanguage.KO)
        val reqDto = CreatePostReqDto(caption = "글", targetMemberIds = listOf(2L))

        given(connectService.listConnections(1L)).willReturn(listOf(connection(2L, "김영희", canShareDaily = false)))
        assertEquals(HttpStatus.BAD_REQUEST, failedStatus { service.createPost(1L, reqDto) })

        given(connectService.listConnections(1L)).willReturn(listOf(connection(2L, "김영희", counterpartSharesDaily = false)))
        assertEquals(10L, service.createPost(1L, reqDto).id)
    }

    @Test
    fun `쓴 사람만 글을 고칠 수 있고 사진과 공개 대상은 그대로다`() {
        given(sharedPostRepository.findSummariesByIdIn(listOf(10L))).willReturn(listOf(summary(10L, authorMemberId = 1L, hasImage = true)))
        given(sharedPostTargetRepository.findAllByPostId(10L)).willReturn(listOf(target(10L, 2L)))
        given(sharedPostRepository.updateCaption(10L, "고친 글")).willReturn(1)

        val post = service.updatePost(1L, 10L, UpdatePostReqDto("고친 글"))

        assertEquals(SharedPostResDto(10L, 1L, "고친 글", hasImage = true, listOf(2L), CREATED_AT), post)
        assertEquals(HttpStatus.FORBIDDEN, failedStatus { service.updatePost(2L, 10L, UpdatePostReqDto("남의 글")) })
        verify(sharedPostRepository, never()).updateCaption(10L, "남의 글")
        verifyNoInteractions(notificationService)
    }

    @Test
    fun `고치는 사이 글이 지워졌으면 404다`() {
        given(sharedPostRepository.findSummariesByIdIn(listOf(10L))).willReturn(listOf(summary(10L, authorMemberId = 1L)))
        given(sharedPostRepository.updateCaption(10L, "고친 글")).willReturn(0)

        assertEquals(HttpStatus.NOT_FOUND, failedStatus { service.updatePost(1L, 10L, UpdatePostReqDto("고친 글")) })
    }

    @Test
    fun `받은 소식을 신고하면 쓴 사람과 신고한 때의 글·사진을 저장하고 운영자에게는 신고 번호만 알린다`() {
        receivedPost(connection(2L, "김영희"), image = byteArrayOf(1, 2, 3))
        val saved = mutableListOf<SharedPostReport>()
        given(sharedPostReportRepository.save(any(SharedPostReport::class.java))).willAnswer {
            saved += it.getArgument<SharedPostReport>(0)
            SharedPostReport(postId = 10L, authorMemberId = 2L, memberId = 1L, reason = "불쾌해요", caption = "글 10", id = 7L)
        }

        val report = service.report(1L, 10L, ReportPostReqDto(" 불쾌해요 "))

        assertEquals(listOf(7L, 10L), listOf(report.id, report.postId))
        val expected = listOf(10L, 2L, 1L, "불쾌해요", "글 10", "image/png")
        assertEquals(expected, saved.single().run { listOf(postId, authorMemberId, memberId, reason, caption, imageContentType) })
        assertContentEquals(byteArrayOf(1, 2, 3), saved.single().imageData)
        verify(notificationService).saveNotice(100L, "엄빠", "신고된 소식을 확인해 주세요. (신고 번호 7)", NotificationKind.AI)
        verifyNoMoreInteractions(notificationService)
    }

    @Test
    fun `사진이 없는 소식을 신고하면 사진을 비워 둔다`() {
        receivedPost(connection(2L, "김영희"))
        val saved = mutableListOf<SharedPostReport>()
        given(sharedPostReportRepository.save(any(SharedPostReport::class.java))).willAnswer {
            saved += it.getArgument<SharedPostReport>(0)
            SharedPostReport(postId = 10L, authorMemberId = 2L, memberId = 1L, reason = "사유", caption = "글 10", id = 7L)
        }

        service.report(1L, 10L, ReportPostReqDto("사유"))

        assertEquals(listOf(2L, null, null), saved.single().run { listOf(authorMemberId, imageData, imageContentType) })
    }

    @Test
    fun `신고하는 사이 소식이 지워졌으면 404이고 신고를 남기지 않는다`() {
        receivedPost(connection(2L, "김영희"))
        given(sharedPostRepository.findById(10L)).willReturn(Optional.empty())

        assertEquals(HttpStatus.NOT_FOUND, failedStatus { service.report(1L, 10L, ReportPostReqDto("사유")) })
        verifyNoInteractions(sharedPostReportRepository, notificationService)
    }

    @Test
    fun `신고한 지 90일이 지난 신고를 삭제한다`() {
        val beforeCall = Instant.now().minus(90, ChronoUnit.DAYS)
        val cutoffs = mutableListOf<Instant>()
        given(sharedPostReportRepository.deleteAllByCreatedAtBefore(anyInstant())).willAnswer {
            cutoffs += it.getArgument<Instant>(0)
            3
        }

        assertEquals(3, service.deleteExpiredReports())

        assertTrue(cutoffs.single() in beforeCall..Instant.now().minus(90, ChronoUnit.DAYS))
    }

    @Test
    fun `쓴 사람이 소식을 지워도 신고는 건드리지 않는다`() {
        val post = SharedPost(authorMemberId = 1L, caption = "글 10", id = 10L)
        given(sharedPostRepository.findById(10L)).willReturn(Optional.of(post))

        service.deletePost(1L, 10L)

        verify(sharedPostRepository).delete(post)
        verifyNoInteractions(sharedPostReportRepository)
    }

    @Test
    fun `볼 수 없는 소식과 내가 쓴 소식은 신고할 수 없다`() {
        receivedPost(connection(2L, "김영희", counterpartSharesDaily = false))
        assertEquals(HttpStatus.NOT_FOUND, failedStatus { service.report(1L, 10L, ReportPostReqDto("사유")) })

        receivedPost()
        assertEquals(HttpStatus.NOT_FOUND, failedStatus { service.report(1L, 10L, ReportPostReqDto("사유")) })

        assertEquals(HttpStatus.FORBIDDEN, failedStatus { service.report(2L, 10L, ReportPostReqDto("사유")) })
        verifyNoInteractions(sharedPostReportRepository, notificationService)
    }

    @Test
    fun `같은 소식을 다시 신고하면 409이고 운영자에게 또 알리지 않는다`() {
        receivedPost(connection(2L, "김영희"))
        given(sharedPostReportRepository.save(any(SharedPostReport::class.java))).willThrow(DataIntegrityViolationException("중복"))

        assertEquals(HttpStatus.CONFLICT, failedStatus { service.report(1L, 10L, ReportPostReqDto("사유")) })
        verifyNoInteractions(notificationService)
    }

    @Test
    fun `운영자 알림이 실패해도 신고는 성공한다`() {
        receivedPost(connection(2L, "김영희"))
        given(sharedPostReportRepository.save(any(SharedPostReport::class.java)))
            .willReturn(SharedPostReport(postId = 10L, authorMemberId = 2L, memberId = 1L, reason = "사유", caption = "글 10", id = 7L))
        given(notificationService.saveNotice(100L, "엄빠", "신고된 소식을 확인해 주세요. (신고 번호 7)", NotificationKind.AI))
            .willThrow(IllegalStateException("없는 회원"))

        assertEquals(7L, service.report(1L, 10L, ReportPostReqDto("사유")).id)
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
        verifyNoInteractions(sharedPostReportRepository)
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
        counterpartSharesDaily: Boolean = true,
    ) = ConnectionResDto(
        id = counterpartMemberId,
        counterpartMemberId = counterpartMemberId,
        relationType = RelationType.PARENT,
        canShareDaily = canShareDaily,
        parentMemberId = counterpartMemberId,
        displayName = displayName,
        counterpartSharesDaily = counterpartSharesDaily,
    )

    private fun receivedPost(
        vararg connections: ConnectionResDto,
        image: ByteArray? = null,
    ) {
        val post = SharedPost(2L, "글 10", imageData = image, imageContentType = image?.let { "image/png" }, id = 10L)
        given(sharedPostRepository.findById(10L)).willReturn(Optional.of(post))
        given(connectService.listConnections(1L)).willReturn(connections.toList())
        given(sharedPostRepository.findSummariesByIdIn(listOf(10L))).willReturn(listOf(summary(10L, authorMemberId = 2L)))
        given(sharedPostTargetRepository.findAllByPostId(10L)).willReturn(listOf(target(10L, 1L)))
    }

    private fun anyInstant(): Instant {
        any(Instant::class.java)
        return Instant.EPOCH
    }

    private fun failedStatus(block: () -> Unit) = assertFailsWith<ExpectedException> { block() }.status

    private companion object {
        val CREATED_AT: Instant = Instant.parse("2026-12-01T00:00:00Z")
    }
}
