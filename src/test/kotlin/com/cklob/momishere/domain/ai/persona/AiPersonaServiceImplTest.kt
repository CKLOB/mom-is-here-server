package com.cklob.momishere.domain.ai.persona

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.springframework.http.HttpStatus
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiPersonaServiceImplTest {
    private val personaRepository = mock(AiPersonaRepository::class.java)
    private val photoRepository = mock(AiPersonaPhotoRepository::class.java)
    private val service = AiPersonaServiceImpl(personaRepository, photoRepository)

    private val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    private val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    @Test
    fun `페르소나를 생성하면 trim된 값으로 저장하고 hasPhoto는 false다`() {
        given(personaRepository.countByMemberId(1L)).willReturn(0L)
        given(personaRepository.save(anyPersona())).willAnswer { invocation ->
            val p = invocation.getArgument<AiPersona>(0)
            AiPersona(
                memberId = p.memberId,
                name = p.name,
                relationLabel = p.relationLabel,
                traits = p.traits,
                tonePreset = p.tonePreset,
                hasPhoto = p.hasPhoto,
                createdAt = p.createdAt,
                updatedAt = p.updatedAt,
                id = 10L,
            )
        }

        val res =
            service.create(
                CreateAiPersonaReqDto(
                    memberId = 1L,
                    name = "  우리 엄마  ",
                    relationLabel = " 엄마 ",
                    traits = "  밥 잘 챙겨 먹으라고 함  ",
                    tonePreset = AiStyle.GENTLE,
                ),
            )

        assertEquals(10L, res.id)
        assertEquals("우리 엄마", res.name)
        assertEquals("엄마", res.relationLabel)
        assertEquals("밥 잘 챙겨 먹으라고 함", res.traits)
        assertEquals(AiStyle.GENTLE, res.tonePreset)
        assertFalse(res.hasPhoto)
    }

    @Test
    fun `회원당 페르소나가 5개이면 추가 생성 시 409 Conflict를 던진다`() {
        given(personaRepository.countByMemberId(1L)).willReturn(5L)

        val ex =
            assertFailsWith<ExpectedException> {
                service.create(CreateAiPersonaReqDto(memberId = 1L, name = "여섯째", relationLabel = "엄마"))
            }

        assertEquals(HttpStatus.CONFLICT, ex.status)
        verify(personaRepository, never()).save(anyPersona())
    }

    @Test
    fun `본인 소유가 아닌 페르소나에 대한 조회 수정 삭제 사진 API는 모두 404다`() {
        given(personaRepository.findByIdAndMemberId(99L, 1L)).willReturn(null)

        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.get(AiPersonaIdReqDto(1L, 99L)) }.status)
        assertEquals(
            HttpStatus.NOT_FOUND,
            assertFailsWith<ExpectedException> { service.update(UpdateAiPersonaReqDto(1L, 99L, name = "변경")) }.status,
        )
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.delete(AiPersonaIdReqDto(1L, 99L)) }.status)
        assertEquals(
            HttpStatus.NOT_FOUND,
            assertFailsWith<ExpectedException> { service.uploadPhoto(UploadAiPersonaPhotoReqDto(1L, 99L, jpegBytes)) }.status,
        )
        assertEquals(HttpStatus.NOT_FOUND, assertFailsWith<ExpectedException> { service.getPhoto(AiPersonaIdReqDto(1L, 99L)) }.status)
        assertEquals(
            HttpStatus.NOT_FOUND,
            assertFailsWith<ExpectedException> { service.deletePhoto(AiPersonaIdReqDto(1L, 99L)) }.status,
        )
        assertEquals(
            HttpStatus.NOT_FOUND,
            assertFailsWith<ExpectedException> { service.findOwnedForPrompt(AiPersonaIdReqDto(1L, 99L)) }.status,
        )
    }

    @Test
    fun `수정 시 생략한 필드는 유지하고 traits에 빈 문자열을 보내면 null로 비운다`() {
        val persona =
            AiPersona(
                memberId = 1L,
                name = "엄마",
                relationLabel = "엄마",
                traits = "기존 특징",
                tonePreset = AiStyle.GENTLE,
                id = 5L,
            )
        given(personaRepository.findByIdAndMemberId(5L, 1L)).willReturn(persona)
        given(personaRepository.save(persona)).willReturn(persona)

        val updated =
            service.update(
                UpdateAiPersonaReqDto(
                    memberId = 1L,
                    personaId = 5L,
                    name = "다정한 엄마",
                    traits = "",
                    tonePreset = AiStyle.CHEERFUL,
                ),
            )

        assertEquals("다정한 엄마", updated.name)
        assertEquals("엄마", updated.relationLabel)
        assertNull(updated.traits)
        assertEquals(AiStyle.CHEERFUL, updated.tonePreset)
    }

    @Test
    fun `수정 시 말투를 생략하면 유지하고 지우라고 하면 null로 비운다`() {
        val persona =
            AiPersona(
                memberId = 1L,
                name = "엄마",
                relationLabel = "엄마",
                tonePreset = AiStyle.GENTLE,
                id = 5L,
            )
        given(personaRepository.findByIdAndMemberId(5L, 1L)).willReturn(persona)
        given(personaRepository.save(persona)).willReturn(persona)

        assertEquals(AiStyle.GENTLE, service.update(UpdateAiPersonaReqDto(1L, 5L, name = "새 이름")).tonePreset)
        assertNull(service.update(UpdateAiPersonaReqDto(1L, 5L, clearTonePreset = true)).tonePreset)
    }

    @Test
    fun `사진을 등록하고 조회하고 삭제하면 hasPhoto와 사진 데이터가 갱신된다`() {
        val persona = AiPersona(memberId = 1L, name = "엄마", relationLabel = "엄마", hasPhoto = false, id = 7L)
        given(personaRepository.findByIdAndMemberId(7L, 1L)).willReturn(persona)
        given(photoRepository.findById(7L)).willReturn(Optional.empty())
        given(photoRepository.save(anyPhoto())).willAnswer { it.getArgument<AiPersonaPhoto>(0) }
        given(personaRepository.save(persona)).willReturn(persona)

        val uploaded = service.uploadPhoto(UploadAiPersonaPhotoReqDto(1L, 7L, pngBytes))
        assertTrue(uploaded.hasPhoto)

        given(photoRepository.findById(7L)).willReturn(Optional.of(AiPersonaPhoto(7L, pngBytes, "image/png")))
        val fetched = service.getPhoto(AiPersonaIdReqDto(1L, 7L))
        assertEquals("image/png", fetched.contentType)
        assertContentEquals(pngBytes, fetched.bytes)

        service.deletePhoto(AiPersonaIdReqDto(1L, 7L))
        assertFalse(persona.hasPhoto)
        verify(photoRepository).deleteAllByPersonaIdIn(listOf(7L))
    }

    @Test
    fun `사진이 있는 페르소나를 삭제하면 사진도 함께 삭제한다`() {
        val persona = AiPersona(memberId = 1L, name = "엄마", relationLabel = "엄마", hasPhoto = true, id = 8L)
        given(personaRepository.findByIdAndMemberId(8L, 1L)).willReturn(persona)

        service.delete(AiPersonaIdReqDto(1L, 8L))

        verify(photoRepository).deleteAllByPersonaIdIn(listOf(8L))
        verify(personaRepository).delete(persona)
    }

    @Test
    fun `회원 탈퇴 이벤트가 오면 회원의 모든 페르소나와 사진을 삭제한다`() {
        val p1 = AiPersona(memberId = 1L, name = "엄마", relationLabel = "엄마", hasPhoto = true, id = 11L)
        val p2 = AiPersona(memberId = 1L, name = "아빠", relationLabel = "아빠", hasPhoto = false, id = 12L)
        given(personaRepository.findAllByMemberId(1L)).willReturn(listOf(p1, p2))

        service.onMemberWithdrawn(MemberWithdrawnEvent(memberId = 1L))

        verify(photoRepository).deleteAllByPersonaIdIn(listOf(11L, 12L))
        verify(personaRepository).deleteAllByMemberId(1L)
    }

    private fun anyPersona(): AiPersona {
        any(AiPersona::class.java)
        return AiPersona(memberId = 0L, name = "", relationLabel = "")
    }

    private fun anyPhoto(): AiPersonaPhoto {
        any(AiPersonaPhoto::class.java)
        return AiPersonaPhoto(personaId = 0L, photoData = ByteArray(0), contentType = "image/jpeg")
    }
}
