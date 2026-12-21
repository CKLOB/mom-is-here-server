package com.cklob.momishere.domain.ai.persona

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus

const val MAX_PERSONAS_PER_MEMBER = 5
const val MAX_PERSONA_PHOTO_BYTES = 2 * 1024 * 1024
const val MAX_PERSONA_NAME_LENGTH = 20
const val MAX_PERSONA_RELATION_LABEL_LENGTH = 10
const val MAX_PERSONA_TRAITS_LENGTH = 500

private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val RIFF_SIGNATURE = byteArrayOf(0x52, 0x49, 0x46, 0x46)
private val WEBP_SIGNATURE = byteArrayOf(0x57, 0x45, 0x42, 0x50)

/**
 * 업로드 바이트의 매직 바이트만 보고 허용된 이미지 형식(JPEG·PNG·WEBP)을 판별한다.
 * 클라이언트가 보낸 Content-Type 헤더를 신뢰하지 않는다.
 */
fun detectAllowedPersonaPhotoType(bytes: ByteArray): String? =
    when {
        isJpeg(bytes) -> "image/jpeg"
        isPng(bytes) -> "image/png"
        isWebp(bytes) -> "image/webp"
        else -> null
    }

/** 크기와 매직 바이트를 검증하고 정규화된 Content-Type을 돌려준다. */
fun validatePersonaPhoto(bytes: ByteArray): String {
    if (bytes.isEmpty()) {
        throw ExpectedException("사진 파일이 비어 있습니다.", HttpStatus.BAD_REQUEST)
    }
    if (bytes.size > MAX_PERSONA_PHOTO_BYTES) {
        throw ExpectedException("사진은 ${MAX_PERSONA_PHOTO_BYTES / 1024 / 1024}MB 이하여야 합니다.", HttpStatus.PAYLOAD_TOO_LARGE)
    }
    return detectAllowedPersonaPhotoType(bytes)
        ?: throw ExpectedException("JPEG, PNG, WEBP 형식의 사진만 올릴 수 있습니다.", HttpStatus.BAD_REQUEST)
}

fun normalizeRequiredText(
    raw: String,
    fieldName: String,
    maxLength: Int,
): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
        throw ExpectedException("${fieldName}은(는) 필수입니다.", HttpStatus.BAD_REQUEST)
    }
    if (trimmed.length > maxLength) {
        throw ExpectedException("${fieldName}은(는) ${maxLength}자 이하여야 합니다.", HttpStatus.BAD_REQUEST)
    }
    return trimmed
}

fun normalizeOptionalTraits(raw: String?): String? {
    if (raw == null) return null
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.length > MAX_PERSONA_TRAITS_LENGTH) {
        throw ExpectedException("특징은 ${MAX_PERSONA_TRAITS_LENGTH}자 이하여야 합니다.", HttpStatus.BAD_REQUEST)
    }
    return trimmed
}

private fun isJpeg(bytes: ByteArray): Boolean =
    bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()

private fun isPng(bytes: ByteArray): Boolean =
    bytes.size >= PNG_SIGNATURE.size &&
        PNG_SIGNATURE.indices.all { bytes[it] == PNG_SIGNATURE[it] }

private fun isWebp(bytes: ByteArray): Boolean =
    bytes.size >= 12 &&
        RIFF_SIGNATURE.indices.all { bytes[it] == RIFF_SIGNATURE[it] } &&
        WEBP_SIGNATURE.indices.all { bytes[8 + it] == WEBP_SIGNATURE[it] }
