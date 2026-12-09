package com.cklob.momishere.domain.ai

import org.mockito.Mockito.mock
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
}
