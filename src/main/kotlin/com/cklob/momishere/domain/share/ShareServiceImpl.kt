package com.cklob.momishere.domain.share

import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionDeletedEvent
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.context.event.EventListener
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class ShareServiceImpl(
    private val sharedPostRepository: SharedPostRepository,
    private val sharedPostTargetRepository: SharedPostTargetRepository,
    private val connectService: ConnectService,
    private val memberService: MemberService,
) : ShareService {
    @Transactional
    override fun createPost(
        memberId: Long,
        reqDto: CreatePostReqDto,
    ): SharedPostResDto {
        requireAllSharing(memberId, reqDto.targetMemberIds)
        val post = sharedPostRepository.save(SharedPost(authorMemberId = memberId, caption = reqDto.caption))
        val targetIds = saveTargets(requireNotNull(post.id), reqDto.targetMemberIds)
        return post.toResDto(targetIds, memberService.findDisplayName(memberId))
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
    override fun updateTargets(
        memberId: Long,
        postId: Long,
        reqDto: UpdateTargetsReqDto,
    ): SharedPostResDto {
        val post = findAuthoredPost(memberId, postId)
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
        val post = findVisiblePost(viewerMemberId, postId, connections)
        val displayName =
            if (post.authorMemberId == viewerMemberId) {
                memberService.findDisplayName(viewerMemberId)
            } else {
                connections.firstOrNull { it.counterpartMemberId == post.authorMemberId }?.displayName
            }
        return post.toResDto(targetIdsOf(postId), displayName)
    }

    override fun getImage(
        viewerMemberId: Long,
        postId: Long,
    ): ImageContent {
        val post = findVisiblePost(viewerMemberId, postId, connectService.listConnections(viewerMemberId))
        val bytes = post.imageData ?: throw ExpectedException("사진이 없는 글입니다.", HttpStatus.NOT_FOUND)
        return ImageContent(bytes = bytes, contentType = post.imageContentType ?: "application/octet-stream")
    }

    override fun listSent(memberId: Long): List<SharedPostResDto> {
        val displayName = memberService.findDisplayName(memberId)
        return sharedPostRepository.findAllByAuthorMemberId(memberId).map {
            it.toResDto(targetIdsOf(requireNotNull(it.id)), displayName)
        }
    }

    override fun listReceived(memberId: Long): List<SharedPostResDto> {
        val postIds = sharedPostTargetRepository.findAllByTargetMemberId(memberId).map { it.postId }.distinct()
        val connections = connectService.listConnections(memberId)
        val sharingIds = sharingMemberIdsOf(connections)
        val displayNames = connections.associate { it.counterpartMemberId to it.displayName }
        return sharedPostRepository
            .findAllById(postIds)
            .filter { it.authorMemberId in sharingIds }
            .map { it.toResDto(targetIdsOf(requireNotNull(it.id)), displayNames[it.authorMemberId]) }
    }

    /** 연결을 끊으면 두 사람 사이의 공개 대상을 지운다. 다시 연결해도 끊기 전의 글은 보이지 않는다. */
    @EventListener
    @Transactional
    fun onConnectionDeleted(event: ConnectionDeletedEvent) {
        val targets = sharedPostTargetRepository.findAllByTargetMemberIdIn(listOf(event.memberLowId, event.memberHighId))
        val authorIdByPostId =
            sharedPostRepository.findAllById(targets.map { it.postId }.distinct()).associate { requireNotNull(it.id) to it.authorMemberId }
        sharedPostTargetRepository.deleteAll(targetsBetween(targets, authorIdByPostId, event.memberLowId, event.memberHighId))
    }

    private fun requireAllSharing(
        memberId: Long,
        targetMemberIds: Collection<Long>,
    ) {
        val unconnected = findUnconnectedTargets(targetMemberIds, sharingMemberIdsOf(memberId))
        if (unconnected.isNotEmpty()) {
            throw ExpectedException("연결되지 않았거나 일상 공유를 끈 사람에게는 공유할 수 없습니다: $unconnected", HttpStatus.BAD_REQUEST)
        }
    }

    private fun sharingMemberIdsOf(memberId: Long): List<Long> = sharingMemberIdsOf(connectService.listConnections(memberId))

    private fun saveTargets(
        postId: Long,
        targetMemberIds: List<Long>,
    ): List<Long> =
        sharedPostTargetRepository.saveAll(targetMemberIds.map { SharedPostTarget(postId = postId, targetMemberId = it) }).map {
            it.targetMemberId
        }

    private fun targetIdsOf(postId: Long): List<Long> = sharedPostTargetRepository.findAllByPostId(postId).map { it.targetMemberId }

    private fun findAuthoredPost(
        memberId: Long,
        postId: Long,
    ): SharedPost {
        val post = findById(postId)
        if (post.authorMemberId != memberId) {
            throw ExpectedException("본인이 올린 글만 바꿀 수 있습니다.", HttpStatus.FORBIDDEN)
        }
        return post
    }

    private fun findVisiblePost(
        viewerMemberId: Long,
        postId: Long,
        connections: List<ConnectionResDto>,
    ): SharedPost {
        val post = findById(postId)
        if (!canView(viewerMemberId, post.authorMemberId, targetIdsOf(postId), sharingMemberIdsOf(connections))) {
            throw ExpectedException("존재하지 않는 글입니다.", HttpStatus.NOT_FOUND)
        }
        return post
    }

    private fun findById(postId: Long): SharedPost =
        sharedPostRepository.findById(postId).orElseThrow {
            ExpectedException("존재하지 않는 글입니다.", HttpStatus.NOT_FOUND)
        }
}
