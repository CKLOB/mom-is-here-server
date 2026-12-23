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

    /** 쓴 사람만 글을 고친다. 사진과 공개 대상은 그대로고 다시 알리지 않는다. */
    fun updatePost(
        memberId: Long,
        postId: Long,
        reqDto: UpdatePostReqDto,
    ): SharedPostResDto

    /** 받은 사람이 지금 볼 수 있는 소식을 신고한다. 저장하고 운영자에게 알리기만 한다. 다시 신고하면 409다. */
    fun report(
        memberId: Long,
        postId: Long,
        reqDto: ReportPostReqDto,
    ): SharedPostReportResDto

    /** 보관 기간이 지난 신고를 삭제하고 삭제 건수를 반환한다. */
    fun deleteExpiredReports(): Int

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
