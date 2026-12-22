package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.SpeechRequest
import com.cklob.momishere.global.ai.client.models.TranscriptionResponse
import com.cklob.momishere.global.ai.withLanguage
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap

/** AI 서비스 `/v1/voice`로 STT·TTS를 한다 (ADR 0015). 오류 분기는 AiServiceClient가 맡는다. */
@Component
class AiSpeechClient(
    private val aiServiceClient: AiServiceClient,
) {
    fun transcribe(
        memberId: Long,
        audio: AudioFile,
        language: MemberLanguage = MemberLanguage.KO,
    ): String {
        val filePart =
            HttpEntity(
                object : ByteArrayResource(audio.bytes) {
                    override fun getFilename() = audio.filename
                },
                HttpHeaders().apply { contentType = MediaType.parseMediaType(audio.contentType) },
            )
        val body =
            LinkedMultiValueMap<String, Any>().apply {
                add("audio", filePart)
                add("language", language.code)
            }
        val response =
            aiServiceClient.call(memberId) {
                it
                    .post()
                    .uri("/v1/voice/transcriptions")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(TranscriptionResponse::class.java)
            }
        return response?.text?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ExpectedException("음성에서 말을 알아듣지 못했습니다. 다시 말해 주세요.", HttpStatus.UNPROCESSABLE_ENTITY)
    }

    /** voiceId가 없으면 기본 합성 음성이다. mp3 바이트를 돌려준다. */
    fun synthesize(
        memberId: Long,
        text: String,
        voiceId: String? = null,
        language: MemberLanguage = MemberLanguage.KO,
    ): ByteArray =
        aiServiceClient
            .call(memberId) {
                it
                    .post()
                    .uri("/v1/voice/speech")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(withLanguage(SpeechRequest(text = text, voiceId = voiceId), language))
                    .retrieve()
                    .body(ByteArray::class.java)
            }?.takeIf { it.isNotEmpty() }
            ?: throw ExpectedException("AI 처리에 실패했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)
}
