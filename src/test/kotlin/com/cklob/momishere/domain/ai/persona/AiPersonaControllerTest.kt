package com.cklob.momishere.domain.ai.persona

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.core.MethodParameter
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.converter.ByteArrayHttpMessageConverter
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import java.time.Instant
import kotlin.test.Test

class AiPersonaControllerTest {
    private val service = mock(AiPersonaService::class.java)
    private val objectMapper =
        ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
    private val mockMvc =
        MockMvcBuilders
            .standaloneSetup(AiPersonaController(service))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(ByteArrayHttpMessageConverter(), MappingJackson2HttpMessageConverter(objectMapper))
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

    private val now = Instant.parse("2026-12-21T07:00:00Z")
    private val sampleRes =
        AiPersonaResDto(
            id = 1L,
            name = "우리 엄마",
            relationLabel = "엄마",
            traits = "다정함",
            tonePreset = AiStyle.GENTLE,
            hasPhoto = false,
            createdAt = now,
            updatedAt = now,
        )

    @Test
    fun `페르소나 생성 시 201과 생성된 페르소나를 반환한다`() {
        given(
            service.create(
                CreateAiPersonaReqDto(
                    memberId = 1L,
                    name = "우리 엄마",
                    relationLabel = "엄마",
                    traits = "다정함",
                    tonePreset = AiStyle.GENTLE,
                ),
            ),
        ).willReturn(sampleRes)

        mockMvc
            .perform(
                post("/v1/ai-personas")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"우리 엄마","relationLabel":"엄마","traits":"다정함","tonePreset":"GENTLE"}"""),
            ).andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(1))
            .andExpect(jsonPath("$.name").value("우리 엄마"))
            .andExpect(jsonPath("$.hasPhoto").value(false))
    }

    @Test
    fun `필드 길이 제한을 넘거나 필수값이 비어 있으면 400을 반환한다`() {
        mockMvc
            .perform(
                post("/v1/ai-personas")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"","relationLabel":"엄마"}"""),
            ).andExpect(status().isBadRequest)

        mockMvc
            .perform(
                post("/v1/ai-personas")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"${"가".repeat(21)}","relationLabel":"엄마"}"""),
            ).andExpect(status().isBadRequest)

        mockMvc
            .perform(
                post("/v1/ai-personas")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"엄마","relationLabel":"${"나".repeat(11)}"}"""),
            ).andExpect(status().isBadRequest)
    }

    @Test
    fun `목록 단건 수정 삭제 엔드포인트가 정상 응답한다`() {
        given(service.list(1L)).willReturn(listOf(sampleRes))
        given(service.get(AiPersonaIdReqDto(1L, 1L))).willReturn(sampleRes)
        given(service.update(UpdateAiPersonaReqDto(1L, 1L, name = "새 이름"))).willReturn(sampleRes.copy(name = "새 이름"))

        mockMvc
            .perform(get("/v1/ai-personas"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].id").value(1))

        mockMvc
            .perform(get("/v1/ai-personas/1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.relationLabel").value("엄마"))

        mockMvc
            .perform(
                patch("/v1/ai-personas/1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"새 이름"}"""),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("새 이름"))

        mockMvc
            .perform(delete("/v1/ai-personas/1"))
            .andExpect(status().isNoContent)
        verify(service).delete(AiPersonaIdReqDto(1L, 1L))
    }

    @Test
    fun `수정 요청의 말투는 생략과 null과 값을 구분해 넘긴다`() {
        given(service.update(UpdateAiPersonaReqDto(1L, 1L, name = "새 이름"))).willReturn(sampleRes)
        given(service.update(UpdateAiPersonaReqDto(1L, 1L, clearTonePreset = true))).willReturn(sampleRes.copy(tonePreset = null))
        given(service.update(UpdateAiPersonaReqDto(1L, 1L, tonePreset = AiStyle.CHEERFUL)))
            .willReturn(sampleRes.copy(tonePreset = AiStyle.CHEERFUL))

        mockMvc
            .perform(
                patch("/v1/ai-personas/1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"새 이름"}"""),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.tonePreset").value("GENTLE"))

        mockMvc
            .perform(
                patch("/v1/ai-personas/1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"tonePreset":null}"""),
            ).andExpect(status().isOk)
        verify(service).update(UpdateAiPersonaReqDto(1L, 1L, clearTonePreset = true))

        mockMvc
            .perform(
                patch("/v1/ai-personas/1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"tonePreset":"CHEERFUL"}"""),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.tonePreset").value("CHEERFUL"))
    }

    @Test
    fun `사진 업로드 조회 삭제가 올바른 상태와 Content-Type으로 응답한다`() {
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val file = MockMultipartFile("photo", "mom.jpg", "image/jpeg", jpegBytes)
        given(service.uploadPhoto(UploadAiPersonaPhotoReqDto(1L, 1L, jpegBytes))).willReturn(sampleRes.copy(hasPhoto = true))
        given(service.getPhoto(AiPersonaIdReqDto(1L, 1L))).willReturn(AiPersonaPhotoContent(jpegBytes, "image/jpeg"))

        mockMvc
            .perform(multipart(HttpMethod.PUT, "/v1/ai-personas/1/photo").file(file))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.hasPhoto").value(true))

        mockMvc
            .perform(get("/v1/ai-personas/1/photo"))
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.IMAGE_JPEG))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
            .andExpect(content().bytes(jpegBytes))

        mockMvc
            .perform(delete("/v1/ai-personas/1/photo"))
            .andExpect(status().isNoContent)
        verify(service).deletePhoto(AiPersonaIdReqDto(1L, 1L))
    }

    @Test
    fun `없는 페르소나 조회 시 404를 반환한다`() {
        willThrow(ExpectedException("페르소나를 찾을 수 없습니다.", HttpStatus.NOT_FOUND))
            .given(service)
            .get(AiPersonaIdReqDto(1L, 99L))

        mockMvc
            .perform(get("/v1/ai-personas/99"))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
    }
}
