package com.cklob.momishere.domain.share

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@Tag(name = "사진·일상 공유")
@RestController
@RequestMapping("/v1/shares")
class ShareController(
    private val shareService: ShareService,
) {
    @Operation(summary = "글 작성", description = "선택한 사람(연결된 사람)에게만 공개됩니다. 사진은 따로 올립니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping
    fun createPost(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreatePostReqDto,
    ): SharedPostResDto = shareService.createPost(memberId, reqDto)

    @Operation(summary = "사진 첨부", description = "5MB 이하 JPEG·PNG·GIF·WEBP·HEIC 사진만 첨부할 수 있습니다. 이미 있으면 바꿉니다.")
    @PutMapping("/{postId}/image", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun attachImage(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable postId: Long,
        @RequestParam("image") image: MultipartFile,
    ): SharedPostResDto =
        shareService.attachImage(memberId, postId, image.bytes, image.contentType ?: MediaType.APPLICATION_OCTET_STREAM_VALUE)

    @Operation(summary = "글 수정", description = "쓴 사람만 글을 바꿀 수 있습니다. 사진과 공개 대상은 그대로입니다.")
    @PatchMapping("/{postId}")
    fun updatePost(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable postId: Long,
        @Valid @RequestBody reqDto: UpdatePostReqDto,
    ): SharedPostResDto = shareService.updatePost(memberId, postId, reqDto)

    @Operation(summary = "소식 신고", description = "받은 소식만 신고할 수 있습니다. 같은 소식을 다시 신고하면 409입니다.")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/{postId}/reports")
    fun report(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable postId: Long,
        @Valid @RequestBody reqDto: ReportPostReqDto,
    ): SharedPostReportResDto = shareService.report(memberId, postId, reqDto)

    @Operation(summary = "공개 대상 변경")
    @PutMapping("/{postId}/targets")
    fun updateTargets(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable postId: Long,
        @Valid @RequestBody reqDto: UpdateTargetsReqDto,
    ): SharedPostResDto = shareService.updateTargets(memberId, postId, reqDto)

    @Operation(summary = "글 삭제")
    @DeleteMapping("/{postId}")
    fun deletePost(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable postId: Long,
    ): ResponseEntity<Void> {
        shareService.deletePost(memberId, postId)
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "글 조회", description = "글쓴이이거나 공개 대상이어야 볼 수 있습니다.")
    @GetMapping("/{postId}")
    fun getPost(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable postId: Long,
    ): SharedPostResDto = shareService.getPost(memberId, postId)

    @Operation(summary = "사진 조회")
    @GetMapping("/{postId}/image")
    fun getImage(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable postId: Long,
    ): ResponseEntity<ByteArray> {
        val image = shareService.getImage(memberId, postId)
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType)).body(image.bytes)
    }

    @Operation(summary = "내가 올린 글 목록")
    @GetMapping("/sent")
    fun listSent(
        @AuthenticationPrincipal memberId: Long,
    ): List<SharedPostResDto> = shareService.listSent(memberId)

    @Operation(summary = "나에게 공유된 글 목록")
    @GetMapping("/received")
    fun listReceived(
        @AuthenticationPrincipal memberId: Long,
    ): List<SharedPostResDto> = shareService.listReceived(memberId)
}
