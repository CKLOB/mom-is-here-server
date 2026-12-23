package com.cklob.momishere.domain.share

import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionDeletedEvent
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.knowhow.tip.TipProperties
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.domain.notification.PushMessage
import com.cklob.momishere.domain.notification.alertOperators
import com.cklob.momishere.domain.notification.saveFamilyNotice
import com.cklob.momishere.domain.notification.saveThenPush
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant

/** 신고한 때부터 신고 기록을 보관하는 기간. 소식을 지워도 이 기간까지 남긴다. */
private val SHARED_POST_REPORT_RETENTION: Duration = Duration.ofDays(90)

@Service
@Transactional(readOnly = true)
class ShareServiceImpl(
    private val sharedPostRepository: SharedPostRepository,
    private val sharedPostTargetRepository: SharedPostTargetRepository,
    private val connectService: ConnectService,
    private val memberService: MemberService,
    private val notificationService: NotificationService,
    private val transactionTemplate: TransactionTemplate,
    private val sharedPostReportRepository: SharedPostReportRepository,
    private val tipProperties: TipProperties,
) : ShareService {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun createPost(
        memberId: Long,
        reqDto: CreatePostReqDto,
    ): SharedPostResDto = transactionTemplate.saveThenPush(notificationService) { savePost(memberId, reqDto) }

    private fun savePost(
        memberId: Long,
        reqDto: CreatePostReqDto,
    ): Pair<SharedPostResDto, List<PushMessage>> {
        requireAllSharing(memberId, reqDto.targetMemberIds)
        val post = sharedPostRepository.save(SharedPost(authorMemberId = memberId, caption = reqDto.caption))
        val targetIds = saveTargets(requireNotNull(post.id), reqDto.targetMemberIds)
        val authorName = memberService.findDisplayName(memberId)
        val pushes =
            targetIds.distinct().mapNotNull {
                val language = memberService.findLanguage(it)
                notificationService.saveFamilyNotice(it, language, newPostMessage(language, authorName))
            }
        return post.toResDto(targetIds, authorName) to pushes
    }

    @Transactional
    override fun attachImage(
        memberId: Long,
        postId: Long,
        imageBytes: ByteArray,
        contentType: String,
    ): SharedPostResDto {
        if (isImageTooLarge(imageBytes.size)) {
            throw ExpectedException("이미지는 ${MAX_IMAGE_BYTES / 1024 / 1024}MB 이하여야 합니다.", HttpStatus.PAYLOAD_TOO_LARGE)
        }
        val imageType =
            toAllowedImageType(contentType)
                ?: throw ExpectedException("JPEG, PNG, GIF, WEBP, HEIC 이미지만 올릴 수 있습니다.", HttpStatus.BAD_REQUEST)
        val post = findAuthoredPost(memberId, postId)
        post.imageData = imageBytes
        post.imageContentType = imageType
        return sharedPostRepository.save(post).toResDto(targetIdsOf(postId), memberService.findDisplayName(memberId))
    }

    @Transactional
    override fun updatePost(
        memberId: Long,
        postId: Long,
        reqDto: UpdatePostReqDto,
    ): SharedPostResDto {
        val post = findSummary(postId)
        requireAuthor(memberId, post.authorMemberId)
        if (sharedPostRepository.updateCaption(postId, reqDto.caption) == 0) throw postNotFound()
        return post.copy(caption = reqDto.caption).toResDto(targetIdsOf(postId), memberService.findDisplayName(memberId))
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun report(
        memberId: Long,
        postId: Long,
        reqDto: ReportPostReqDto,
    ): SharedPostReportResDto {
        val report =
            try {
                requireNotNull(transactionTemplate.execute { saveReport(memberId, postId, reqDto) })
            } catch (e: DataIntegrityViolationException) {
                // (post_id, member_id) 유일 제약이 두 번 누른 신고를 막는다.
                throw ExpectedException("이미 신고한 소식입니다.", HttpStatus.CONFLICT)
            }
        log.warn("Shared post reported reportId={} postId={}", report.id, postId)
        // 운영자 목록은 팁 신고와 같은 TIP_OPERATOR_MEMBER_IDS를 쓴다. 가족끼리 나눈 글이라 알림에 내용을 넣지 않는다.
        notificationService.alertOperators(tipProperties.operatorMemberIds, "신고된 소식을 확인해 주세요. (신고 번호 ${report.id})")
        return report
    }

    private fun saveReport(
        memberId: Long,
        postId: Long,
        reqDto: ReportPostReqDto,
    ): SharedPostReportResDto {
        val authorMemberId = findSummary(postId).authorMemberId
        if (authorMemberId == memberId) throw ExpectedException("받은 소식만 신고할 수 있습니다.", HttpStatus.FORBIDDEN)
        requireVisible(memberId, authorMemberId, targetIdsOf(postId), connectService.listConnections(memberId))
        // 사진은 최대 5MB라서 신고할 수 있는지 확인한 뒤에 읽는다. 글과 사진은 한 번에 읽어 같은 때의 것을 남긴다.
        val post = findById(postId)
        return sharedPostReportRepository
            .save(
                SharedPostReport(
                    postId = postId,
                    authorMemberId = authorMemberId,
                    memberId = memberId,
                    reason = reqDto.reason.trim(),
                    caption = post.caption,
                    imageData = post.imageData,
                    imageContentType = post.imageContentType,
                ),
            ).toResDto()
    }

    @Transactional
    override fun deleteExpiredReports(): Int {
        val deleted = sharedPostReportRepository.deleteAllByCreatedAtBefore(Instant.now() - SHARED_POST_REPORT_RETENTION)
        if (deleted > 0) log.info("Deleted {} expired shared post reports", deleted)
        return deleted
    }

    @Transactional
    override fun updateTargets(
        memberId: Long,
        postId: Long,
        reqDto: UpdateTargetsReqDto,
    ): SharedPostResDto {
        val post = findSummary(postId)
        requireAuthor(memberId, post.authorMemberId)
        requireAllSharing(memberId, reqDto.targetMemberIds)
        sharedPostTargetRepository.deleteAllByPostId(postId)
        val targetIds = saveTargets(postId, reqDto.targetMemberIds)
        return post.toResDto(targetIds, memberService.findDisplayName(memberId))
    }

    @Transactional
    override fun deletePost(
        memberId: Long,
        postId: Long,
    ) {
        val post = findAuthoredPost(memberId, postId)
        sharedPostTargetRepository.deleteAllByPostId(postId)
        sharedPostRepository.delete(post)
    }

    override fun getPost(
        viewerMemberId: Long,
        postId: Long,
    ): SharedPostResDto {
        val connections = connectService.listConnections(viewerMemberId)
        val post = findSummary(postId)
        val targetIds = targetIdsOf(postId)
        requireVisible(viewerMemberId, post.authorMemberId, targetIds, connections)
        val displayName =
            if (post.authorMemberId == viewerMemberId) {
                memberService.findDisplayName(viewerMemberId)
            } else {
                connections.firstOrNull { it.counterpartMemberId == post.authorMemberId }?.displayName
            }
        return post.toResDto(targetIds, displayName)
    }

    override fun getImage(
        viewerMemberId: Long,
        postId: Long,
    ): ImageContent {
        val connections = connectService.listConnections(viewerMemberId)
        val post = findById(postId)
        requireVisible(viewerMemberId, post.authorMemberId, targetIdsOf(postId), connections)
        val bytes = post.imageData ?: throw ExpectedException("사진이 없는 글입니다.", HttpStatus.NOT_FOUND)
        return ImageContent(bytes = bytes, contentType = post.imageContentType ?: "application/octet-stream")
    }

    override fun listSent(memberId: Long): List<SharedPostResDto> {
        val displayName = memberService.findDisplayName(memberId)
        val posts = sharedPostRepository.findSummariesByAuthorMemberId(memberId)
        val targetIds = targetIdsByPostId(posts)
        return posts.map { it.toResDto(targetIds[it.id].orEmpty(), displayName) }
    }

    override fun listReceived(memberId: Long): List<SharedPostResDto> {
        val postIds = sharedPostTargetRepository.findAllByTargetMemberId(memberId).map { it.postId }.distinct()
        val connections = connectService.listConnections(memberId)
        val sharingIds = sharingAuthorIdsOf(connections)
        val displayNames = connections.associate { it.counterpartMemberId to it.displayName }
        val posts = findSummaries(postIds).filter { it.authorMemberId in sharingIds }
        val targetIds = targetIdsByPostId(posts)
        return posts.map { it.toResDto(targetIds[it.id].orEmpty(), displayNames[it.authorMemberId]) }
    }

    /** 연결을 끊으면 두 사람 사이의 공개 대상을 지운다. 다시 연결해도 끊기 전의 글은 보이지 않는다. */
    @EventListener
    @Transactional
    fun onConnectionDeleted(event: ConnectionDeletedEvent) {
        val targets = sharedPostTargetRepository.findAllByTargetMemberIdIn(listOf(event.memberLowId, event.memberHighId))
        val authorIdByPostId = findSummaries(targets.map { it.postId }.distinct()).associate { it.id to it.authorMemberId }
        sharedPostTargetRepository.deleteAll(targetsBetween(targets, authorIdByPostId, event.memberLowId, event.memberHighId))
    }

    private fun requireAllSharing(
        memberId: Long,
        targetMemberIds: Collection<Long>,
    ) {
        val unconnected = findUnconnectedTargets(targetMemberIds, shareableMemberIdsOf(connectService.listConnections(memberId)))
        if (unconnected.isNotEmpty()) {
            throw ExpectedException("연결되지 않았거나 내가 일상 공유를 끈 사람에게는 공유할 수 없습니다: $unconnected", HttpStatus.BAD_REQUEST)
        }
    }

    private fun saveTargets(
        postId: Long,
        targetMemberIds: List<Long>,
    ): List<Long> =
        sharedPostTargetRepository.saveAll(targetMemberIds.map { SharedPostTarget(postId = postId, targetMemberId = it) }).map {
            it.targetMemberId
        }

    private fun targetIdsOf(postId: Long): List<Long> = sharedPostTargetRepository.findAllByPostId(postId).map { it.targetMemberId }

    private fun targetIdsByPostId(posts: List<SharedPostSummary>): Map<Long, List<Long>> =
        if (posts.isEmpty()) {
            emptyMap()
        } else {
            sharedPostTargetRepository.findAllByPostIdIn(posts.map { it.id }).groupBy({ it.postId }, { it.targetMemberId })
        }

    private fun findAuthoredPost(
        memberId: Long,
        postId: Long,
    ): SharedPost {
        val post = findById(postId)
        requireAuthor(memberId, post.authorMemberId)
        return post
    }

    private fun requireAuthor(
        memberId: Long,
        authorMemberId: Long,
    ) {
        if (authorMemberId != memberId) {
            throw ExpectedException("본인이 올린 글만 바꿀 수 있습니다.", HttpStatus.FORBIDDEN)
        }
    }

    private fun requireVisible(
        viewerMemberId: Long,
        authorMemberId: Long,
        targetMemberIds: List<Long>,
        connections: List<ConnectionResDto>,
    ) {
        if (!canView(viewerMemberId, authorMemberId, targetMemberIds, sharingAuthorIdsOf(connections))) {
            throw postNotFound()
        }
    }

    private fun findSummary(postId: Long): SharedPostSummary = findSummaries(listOf(postId)).firstOrNull() ?: throw postNotFound()

    private fun findSummaries(postIds: List<Long>): List<SharedPostSummary> =
        if (postIds.isEmpty()) emptyList() else sharedPostRepository.findSummariesByIdIn(postIds)

    private fun findById(postId: Long): SharedPost = sharedPostRepository.findById(postId).orElseThrow { postNotFound() }

    private fun postNotFound() = ExpectedException("존재하지 않는 글입니다.", HttpStatus.NOT_FOUND)
}
