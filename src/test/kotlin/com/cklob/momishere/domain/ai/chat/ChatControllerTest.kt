package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.action.ActionResult
import com.cklob.momishere.domain.ai.action.ActionStatus
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.core.MethodParameter
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import java.time.Instant
import kotlin.test.Test

class ChatControllerTest {
    private val chatService = mock(ChatService::class.java)
    private val objectMapper =
        ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(ChatController(chatService))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(MappingJackson2HttpMessageConverter(objectMapper))
            .setCustomArgumentResolvers(
                object : HandlerMethodArgumentResolver {
                    override fun supportsParameter(parameter: MethodParameter): Boolean =
                        parameter.hasParameterAnnotation(AuthenticationPrincipal::class.java)

                    override fun resolveArgument(
                        parameter: MethodParameter,
                        mavContainer: ModelAndViewContainer?,
                        webRequest: NativeWebRequest,
                        binderFactory: WebDataBinderFactory?,
                    ): Any = 1L
                },
            ).build()

    @Test
    fun `대화 목록 조회 시 커서 응답 형식으로 반환한다`() {
        given(chatService.listConversations(ListConversationsReqDto(memberId = 1L, cursor = "", size = 10))).willReturn(
            AiConversationListResDto(
                items =
                    listOf(
                        AiConversationSummaryResDto(
                            conversationId = 30L,
                            title = "김치 국물 빼는 법",
                            lastMessagePreview = "찬물로 먼저 헹궈 보세요.",
                            lastMessageAt = Instant.parse("2026-12-18T00:00:00Z"),
                            cloneId = 7L,
                            personaId = 5L,
                        ),
                        AiConversationSummaryResDto(
                            conversationId = 20L,
                            title = "수건 삶기",
                            lastMessagePreview = "과탄산소다를 넣어 보세요.",
                            lastMessageAt = Instant.parse("2026-12-17T00:00:00Z"),
                            cloneId = null,
                            personaId = null,
                        ),
                    ),
                nextCursor = "cursor-token",
                hasNext = true,
            ),
        )

        mockMvc
            .perform(get("/v1/ai-conversations").param("cursor", "").param("size", "10"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items[0].conversationId").value(30))
            .andExpect(jsonPath("$.items[0].title").value("김치 국물 빼는 법"))
            .andExpect(jsonPath("$.items[0].lastMessagePreview").value("찬물로 먼저 헹궈 보세요."))
            .andExpect(jsonPath("$.items[0].lastMessageAt").value("2026-12-18T00:00:00Z"))
            .andExpect(jsonPath("$.items[0].cloneId").value(7))
            .andExpect(jsonPath("$.items[1].cloneId").isEmpty)
            .andExpect(jsonPath("$.items[0].personaId").value(5))
            .andExpect(jsonPath("$.items[1].personaId").isEmpty)
            .andExpect(jsonPath("$.nextCursor").value("cursor-token"))
            .andExpect(jsonPath("$.hasNext").value(true))
    }

    @Test
    fun `size가 허용 범위를 벗어나면 400을 반환한다`() {
        mockMvc
            .perform(get("/v1/ai-conversations").param("size", "0"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))

        mockMvc
            .perform(get("/v1/ai-conversations").param("size", "101"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
    }

    @Test
    fun `대화 삭제 시 204를 반환한다`() {
        mockMvc
            .perform(delete("/v1/ai-conversations/30"))
            .andExpect(status().isNoContent)

        verify(chatService).deleteConversation(DeleteConversationReqDto(memberId = 1L, conversationId = 30L))
    }

    @Test
    fun `없는 대화나 타인 대화 삭제 시 404를 반환한다`() {
        willThrow(ExpectedException("대화를 찾을 수 없습니다.", HttpStatus.NOT_FOUND))
            .given(chatService)
            .deleteConversation(DeleteConversationReqDto(memberId = 1L, conversationId = 99L))

        mockMvc
            .perform(delete("/v1/ai-conversations/99"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
    }

    @Test
    fun `requestId는 없어도 되고 64자를 넘으면 400이다`() {
        val sent = SendChatQuestionReqDto(memberId = 1L, conversationId = null, question = "우유 추가해줘", requestId = "a".repeat(64))
        given(chatService.send(sent)).willReturn(answer())
        given(chatService.send(sent.copy(requestId = null))).willReturn(answer())

        fun ask(requestId: String) =
            mockMvc.perform(
                post("/v1/ai-conversations")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"question":"우유 추가해줘"$requestId}"""),
            )

        ask(""","requestId":"${"a".repeat(64)}"""").andExpect(status().isOk)
        ask("").andExpect(status().isOk).andExpect(jsonPath("$.actions[0].undoable").value(true))
        ask(""","requestId":" """").andExpect(status().isOk)
        ask(""","requestId":"${"a".repeat(65)}"""").andExpect(status().isBadRequest)
    }

    private fun answer() =
        ChatMessageResDto(
            id = 2L,
            conversationId = 1L,
            role = ChatRole.ASSISTANT,
            content = "우유 넣어 뒀어.",
            sources = emptyList(),
            familySources = emptyList(),
            suggestedTasks = emptyList(),
            askParent = null,
            personaId = null,
            createdAt = Instant.parse("2026-12-24T00:00:00Z"),
            actions = listOf(ActionResult("ADD_SHOPPING", ActionStatus.DONE, "장보기에 '우유'를 추가했어요.", actionId = 101L, undoable = true)),
        )
}
