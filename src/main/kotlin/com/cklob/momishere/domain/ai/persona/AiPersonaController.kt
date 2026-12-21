package com.cklob.momishere.domain.ai.persona

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.CacheControl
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

@Tag(name = "AI 페르소나")
@RestController
@RequestMapping("/v1/ai-personas")
class AiPersonaController(
    private val aiPersonaService: AiPersonaService,
) {
    @Operation(summary = "AI 페르소나 생성", description = "사용자 지정 AI 페르소나를 만듭니다. 회원당 최대 5개까지 만들 수 있습니다.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @AuthenticationPrincipal memberId: Long,
        @Valid @RequestBody reqDto: CreateAiPersonaBodyReqDto,
    ): AiPersonaResDto = aiPersonaService.create(reqDto.toServiceReqDto(memberId))

    @Operation(summary = "내 AI 페르소나 목록 조회", description = "본인이 만든 AI 페르소나 목록을 생성 순으로 돌려줍니다.")
    @GetMapping
    fun list(
        @AuthenticationPrincipal memberId: Long,
    ): List<AiPersonaResDto> = aiPersonaService.list(memberId)

    @Operation(summary = "AI 페르소나 단건 조회", description = "본인의 AI 페르소나를 조회합니다. 타인 소유이거나 없으면 404입니다.")
    @GetMapping("/{personaId}")
    fun get(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable personaId: Long,
    ): AiPersonaResDto = aiPersonaService.get(AiPersonaIdReqDto(memberId, personaId))

    @Operation(summary = "AI 페르소나 수정", description = "본인의 AI 페르소나 정보를 부분 수정합니다.")
    @PatchMapping("/{personaId}")
    fun update(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable personaId: Long,
        @Valid @RequestBody reqDto: UpdateAiPersonaBodyReqDto,
    ): AiPersonaResDto = aiPersonaService.update(reqDto.toServiceReqDto(memberId, personaId))

    @Operation(summary = "AI 페르소나 삭제", description = "본인의 AI 페르소나와 등록된 사진을 함께 삭제합니다.")
    @DeleteMapping("/{personaId}")
    fun delete(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable personaId: Long,
    ): ResponseEntity<Void> {
        aiPersonaService.delete(AiPersonaIdReqDto(memberId, personaId))
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "AI 페르소나 사진 등록·교체", description = "2MB 이하 JPEG·PNG·WEBP 사진만 올릴 수 있습니다. 이미 있으면 교체합니다.")
    @PutMapping("/{personaId}/photo", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun uploadPhoto(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable personaId: Long,
        @RequestParam("photo") photo: MultipartFile,
    ): AiPersonaResDto = aiPersonaService.uploadPhoto(UploadAiPersonaPhotoReqDto(memberId, personaId, photo.bytes))

    @Operation(summary = "AI 페르소나 사진 조회", description = "본인 페르소나의 사진을 원본 Content-Type으로 돌려줍니다.")
    @GetMapping("/{personaId}/photo")
    fun getPhoto(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable personaId: Long,
    ): ResponseEntity<ByteArray> {
        val photo = aiPersonaService.getPhoto(AiPersonaIdReqDto(memberId, personaId))
        return ResponseEntity
            .ok()
            .contentType(MediaType.parseMediaType(photo.contentType))
            .cacheControl(CacheControl.noStore().cachePrivate())
            .body(photo.bytes)
    }

    @Operation(summary = "AI 페르소나 사진 삭제", description = "본인 페르소나에 등록된 사진을 삭제합니다.")
    @DeleteMapping("/{personaId}/photo")
    fun deletePhoto(
        @AuthenticationPrincipal memberId: Long,
        @PathVariable personaId: Long,
    ): ResponseEntity<Void> {
        aiPersonaService.deletePhoto(AiPersonaIdReqDto(memberId, personaId))
        return ResponseEntity.noContent().build()
    }
}
