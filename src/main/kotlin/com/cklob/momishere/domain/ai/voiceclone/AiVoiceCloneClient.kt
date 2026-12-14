package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.voice.AudioFile
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.VoiceCloneResponse
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap

/** AI 서비스 `/v1/voice/clones`로 음색을 만들고 지운다 (ADR 0015). 오류 분기는 AiServiceClient가 맡는다. */
@Component
class AiVoiceCloneClient(
    private val aiServiceClient: AiServiceClient,
) {
    /** 합성에 쓸 voiceId를 돌려준다. */
    fun createVoice(
        memberId: Long,
        sample: AudioFile,
    ): String {
        val filePart =
            HttpEntity(
                object : ByteArrayResource(sample.bytes) {
                    override fun getFilename() = sample.filename
                },
                HttpHeaders().apply { contentType = MediaType.parseMediaType(sample.contentType) },
            )
        val body = LinkedMultiValueMap<String, Any>().apply { add("audio", filePart) }
        val response =
            aiServiceClient.call(memberId) {
                it
                    .post()
                    .uri("/v1/voice/clones")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(VoiceCloneResponse::class.java)
            }
        return response?.voiceId?.takeIf { it.isNotBlank() }
            ?: throw ExpectedException("음색 처리에 실패했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)
    }

    /** 이미 없는 음색도 AI 서비스가 204로 답한다. */
    fun deleteVoice(
        memberId: Long,
        voiceId: String,
    ) {
        aiServiceClient.call(memberId) {
            it
                .delete()
                .uri("/v1/voice/clones/{voiceId}", voiceId)
                .retrieve()
                .toBodilessEntity()
        }
    }
}
