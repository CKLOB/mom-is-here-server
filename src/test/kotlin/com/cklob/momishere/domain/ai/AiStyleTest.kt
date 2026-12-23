package com.cklob.momishere.domain.ai

import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AiStyleTest {
    @Test
    fun `모든 스타일의 지시문은 스타일 지시와 비난 금지 규칙을 함께 담는다`() {
        AiStyle.entries.forEach {
            val instruction = promptInstruction(it)

            assertTrue(instruction.contains(it.instruction))
            assertTrue(instruction.contains(NO_BLAME_RULE))
        }
    }

    @Test
    fun `스타일마다 지시문이 다르다`() {
        assertEquals(
            AiStyle.entries.size,
            AiStyle.entries
                .map { promptInstruction(it) }
                .distinct()
                .size,
        )
    }

    @Test
    fun `설정이 없으면 기본 스타일을 돌려준다`() {
        val repository = mock(AiStyleSettingRepository::class.java)
        `when`(repository.findById(1L)).thenReturn(Optional.empty())

        val resDto = AiStyleServiceImpl(repository).get(GetAiStyleReqDto(memberId = 1L))

        assertEquals(AiStyle.DEFAULT, resDto.style)
    }

    @Test
    fun `설정한 스타일의 지시문을 돌려준다`() {
        val repository = mock(AiStyleSettingRepository::class.java)
        `when`(repository.findById(1L)).thenReturn(Optional.of(AiStyleSetting(memberId = 1L, style = AiStyle.CHEERFUL)))

        val instruction = AiStyleServiceImpl(repository).getPromptInstruction(GetAiStyleReqDto(memberId = 1L))

        assertEquals(promptInstruction(AiStyle.CHEERFUL), instruction)
    }

    // 설정 행이 없는 회원이 연달아 저장해도 유일 제약에 걸리지 않도록 upsert 한 문장으로 저장한다 (#229).
    @Test
    fun `스타일을 바꾸면 find-or-create 없이 upsert 한 문장으로 저장한다`() {
        val repository = mock(AiStyleSettingRepository::class.java)

        val resDto = AiStyleServiceImpl(repository).update(UpdateAiStyleReqDto(memberId = 1L, style = AiStyle.PRACTICAL))

        verify(repository).saveStyle(1L, "PRACTICAL")
        verify(repository, never()).save(anyAiStyleSetting())
        assertEquals(AiStyle.PRACTICAL, resDto.style)
    }

    private fun anyAiStyleSetting(): AiStyleSetting {
        any(AiStyleSetting::class.java)
        return AiStyleSetting(memberId = 0L, style = AiStyle.GENTLE)
    }
}
