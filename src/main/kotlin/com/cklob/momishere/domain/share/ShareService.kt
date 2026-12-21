package com.cklob.momishere.domain.share

interface ShareService {
    /** targetMemberIds는 전부 작성자와 연결되어 있어야 한다. */
    fun createPost(
        memberId: Long,
        reqDto: CreatePostReqDto,
    ): SharedPostResDto

    fun attachImage(
        memberId: Long,
        postId: Long,
        imageBytes: ByteArray,
        contentType: String,
    ): SharedPostResDto

    /** 공개 대상을 통째로 바꾼다. */
    fun updateTargets(
        memberId: Long,
        postId: Long,
        reqDto: UpdateTargetsReqDto,
    ): SharedPostResDto

    fun deletePost(
        memberId: Long,
        postId: Long,
    )

    /** 글쓴이거나 공개 대상이어야 볼 수 있다. 아니면 존재 자체를 숨긴다. */
    fun getPost(
        viewerMemberId: Long,
        postId: Long,
    ): SharedPostResDto

    fun getImage(
        viewerMemberId: Long,
        postId: Long,
    ): ImageContent

    fun listSent(memberId: Long): List<SharedPostResDto>

    fun listReceived(memberId: Long): List<SharedPostResDto>
}

data class ImageContent(
    val bytes: ByteArray,
    val contentType: String,
)
