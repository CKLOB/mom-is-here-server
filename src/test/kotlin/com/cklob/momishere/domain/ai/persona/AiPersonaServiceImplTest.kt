package com.cklob.momishere.domain.ai.persona

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.call.CallPersona
import com.cklob.momishere.domain.ai.call.RelationGroup
import com.cklob.momishere.domain.ai.voice.DefaultVoiceOption
import com.cklob.momishere.domain.ai.voice.DefaultVoiceProperties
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
    private val voices =
        DefaultVoiceProperties(
            listOf(
                DefaultVoiceOption(key = "mom-warm", persona = CallPersona.MOM, name = "포근한 목소리", voiceId = "MomWarm1"),
                DefaultVoiceOption(key = "dad-calm", persona = CallPersona.DAD, name = "차분한 목소리", voiceId = "DadCalm1"),
            ),
        )
    private val service = AiPersonaServiceImpl(personaRepository, photoRepository, voices)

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

    @Test
    fun `고른 목소리를 저장하고 채팅과 통화 연동 정보에 담는다`() {
        val persona = givenSavedPersona(voiceKey = null)

        val updated = service.update(UpdateAiPersonaReqDto(1L, 5L, voiceKey = "mom-warm"))

        assertEquals("mom-warm", updated.voiceKey)
        assertEquals("mom-warm", persona.voiceKey)
        assertEquals("mom-warm", service.findOwnedForPrompt(AiPersonaIdReqDto(1L, 5L)).voiceKey)
    }

    @Test
    fun `만들 때 고른 목소리도 저장한다`() {
        given(personaRepository.save(anyPersona())).willAnswer {
            val p = it.getArgument<AiPersona>(0)
            AiPersona(memberId = p.memberId, name = p.name, relationLabel = p.relationLabel, voiceKey = p.voiceKey, id = 10L)
        }

        val created = service.create(CreateAiPersonaReqDto(memberId = 1L, name = "엄마", relationLabel = "엄마", voiceKey = "mom-warm"))

        assertEquals("mom-warm", created.voiceKey)
    }

    @Test
    fun `목록에 없는 목소리는 400이고 저장하지 않는다`() {
        val persona = givenSavedPersona(voiceKey = "mom-warm")

        listOf<() -> Any>(
            { service.update(UpdateAiPersonaReqDto(1L, 5L, voiceKey = "nope")) },
            { service.create(CreateAiPersonaReqDto(memberId = 1L, name = "엄마", relationLabel = "엄마", voiceKey = "nope")) },
        ).forEach { assertEquals(HttpStatus.BAD_REQUEST, assertFailsWith<ExpectedException> { it() }.status) }

        assertEquals("mom-warm", persona.voiceKey)
        verify(personaRepository, never()).save(anyPersona())
    }

    @Test
    fun `목소리를 생략하면 그대로 두고 빈 문자열이면 기본으로 되돌린다`() {
        val persona = givenSavedPersona(voiceKey = "mom-warm")

        assertEquals("mom-warm", service.update(UpdateAiPersonaReqDto(1L, 5L, name = "새 이름")).voiceKey)
        // 음성 묶음이 같은 관계로 바꾸면 고른 목소리를 유지한다
        assertEquals("mom-warm", service.update(UpdateAiPersonaReqDto(1L, 5L, relationLabel = "할머니")).voiceKey)
        assertNull(service.update(UpdateAiPersonaReqDto(1L, 5L, voiceKey = "")).voiceKey)
        assertNull(persona.voiceKey)
    }

    @Test
    fun `엄마를 아빠로 바꾸면 엄마 목소리를 지우고 함께 고른 목소리는 저장한다`() {
        givenSavedPersona(voiceKey = "mom-warm")

        assertNull(service.update(UpdateAiPersonaReqDto(1L, 5L, relationLabel = "아빠")).voiceKey)
        assertEquals("mom-warm", service.update(UpdateAiPersonaReqDto(1L, 5L, relationLabel = "엄마", voiceKey = "mom-warm")).voiceKey)
        assertEquals("dad-calm", service.update(UpdateAiPersonaReqDto(1L, 5L, relationLabel = "아빠", voiceKey = "dad-calm")).voiceKey)
    }

    @Test
    fun `설정에서 빠진 목소리는 고르지 않은 것으로 보여 준다`() {
        givenSavedPersona(voiceKey = "removed-voice")

        assertNull(service.get(AiPersonaIdReqDto(1L, 5L)).voiceKey)
    }

    @Test
    fun `할아버지에서 형오빠로 바꾸면 할아버지로 나눠 둔 목소리는 지운다`() {
        val voicesWithGrandpa =
            DefaultVoiceProperties(
                listOf(
                    DefaultVoiceOption(key = "dad-calm", persona = CallPersona.DAD, name = "차분한 목소리", voiceId = "DadCalm1"),
                    DefaultVoiceOption(
                        key = "grandpa-steady",
                        persona = CallPersona.DAD,
                        relation = RelationGroup.GRANDPA,
                        name = "점잖은 할아버지 목소리",
                        voiceId = "GrandpaSteady1",
                    ),
                ),
            )
        val serviceWithGrandpa = AiPersonaServiceImpl(personaRepository, photoRepository, voicesWithGrandpa)
        val persona = AiPersona(memberId = 1L, name = "할아버지", relationLabel = "할아버지", voiceKey = "grandpa-steady", id = 5L)
        given(personaRepository.findByIdAndMemberId(5L, 1L)).willReturn(persona)
        given(personaRepository.save(persona)).willReturn(persona)

        // 형오빠는 아빠 쪽(DAD)이지만 할아버지로만 나눠 둔 목소리는 안 어울려 지운다
        assertNull(serviceWithGrandpa.update(UpdateAiPersonaReqDto(1L, 5L, relationLabel = "형")).voiceKey)
        // 할아버지로 다시 돌아가면 나눠 둔 목소리를 다시 쓸 수 있다
        persona.voiceKey = "grandpa-steady"
        assertEquals(
            "grandpa-steady",
            serviceWithGrandpa.update(UpdateAiPersonaReqDto(1L, 5L, relationLabel = "할아버지")).voiceKey,
        )
        // 할아버지로 안 나눈 일반 아빠 목소리는 형오빠로 바꿔도 유지한다
        persona.voiceKey = "dad-calm"
        assertEquals(
            "dad-calm",
            serviceWithGrandpa.update(UpdateAiPersonaReqDto(1L, 5L, relationLabel = "형")).voiceKey,
        )
    }

    private fun givenSavedPersona(voiceKey: String?): AiPersona {
        val persona = AiPersona(memberId = 1L, name = "엄마", relationLabel = "엄마", voiceKey = voiceKey, id = 5L)
        given(personaRepository.findByIdAndMemberId(5L, 1L)).willReturn(persona)
        given(personaRepository.save(persona)).willReturn(persona)
        return persona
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
