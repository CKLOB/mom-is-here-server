package com.cklob.momishere.domain.ai.persona

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AiPersonaSupportTest {
    @Test
    fun `JPEG PNG WEBP 매직 바이트를 정확히 판별한다`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
        val webp =
            byteArrayOf(
                0x52,
                0x49,
                0x46,
                0x46,
                0x24,
                0x00,
                0x00,
                0x00,
                0x57,
                0x45,
                0x42,
                0x50,
            )

        assertEquals("image/jpeg", detectAllowedPersonaPhotoType(jpeg))
        assertEquals("image/png", detectAllowedPersonaPhotoType(png))
        assertEquals("image/webp", detectAllowedPersonaPhotoType(webp))
    }

    @Test
    fun `허용되지 않은 형식이나 손상된 바이트는 null을 반환한다`() {
        val gif = "GIF89a......".toByteArray()
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".toByteArray()
        val riffNotWebp = "RIFF1234WAVE".toByteArray()
        val tooShort = byteArrayOf(0xFF.toByte(), 0xD8.toByte())

        assertNull(detectAllowedPersonaPhotoType(gif))
        assertNull(detectAllowedPersonaPhotoType(svg))
        assertNull(detectAllowedPersonaPhotoType(riffNotWebp))
        assertNull(detectAllowedPersonaPhotoType(tooShort))
    }

    @Test
    fun `사진 검증은 빈 파일 400, 2MB 초과 413, 미지원 형식 400을 던진다`() {
        val emptyEx = assertFailsWith<ExpectedException> { validatePersonaPhoto(ByteArray(0)) }
        assertEquals(HttpStatus.BAD_REQUEST, emptyEx.status)

        val oversized =
            ByteArray(MAX_PERSONA_PHOTO_BYTES + 1).apply {
                this[0] = 0xFF.toByte()
                this[1] = 0xD8.toByte()
                this[2] = 0xFF.toByte()
            }
        val tooLargeEx = assertFailsWith<ExpectedException> { validatePersonaPhoto(oversized) }
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, tooLargeEx.status)

        val exactLimit =
            ByteArray(MAX_PERSONA_PHOTO_BYTES).apply {
                this[0] = 0xFF.toByte()
                this[1] = 0xD8.toByte()
                this[2] = 0xFF.toByte()
            }
        assertEquals("image/jpeg", validatePersonaPhoto(exactLimit))

        val svgEx = assertFailsWith<ExpectedException> { validatePersonaPhoto("<svg/>".toByteArray()) }
        assertEquals(HttpStatus.BAD_REQUEST, svgEx.status)
    }

    @Test
    fun `필수 텍스트와 선택 특징의 공백과 길이를 정규화하고 검증한다`() {
        assertEquals("엄마", normalizeRequiredText("  엄마  ", "이름", 20))
        assertEquals(
            HttpStatus.BAD_REQUEST,
            assertFailsWith<ExpectedException> { normalizeRequiredText("   ", "이름", 20) }.status,
        )
        assertEquals(
            HttpStatus.BAD_REQUEST,
            assertFailsWith<ExpectedException> { normalizeRequiredText("가".repeat(21), "이름", 20) }.status,
        )

        assertNull(normalizeOptionalTraits(null))
        assertNull(normalizeOptionalTraits("   "))
        assertEquals("다정함", normalizeOptionalTraits("  다정함  "))
        assertEquals(
            HttpStatus.BAD_REQUEST,
            assertFailsWith<ExpectedException> { normalizeOptionalTraits("가".repeat(501)) }.status,
        )
    }
}
