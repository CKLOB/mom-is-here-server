package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.voice.AudioFile
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.Problem
import com.cklob.momishere.global.ai.client.models.VoiceCloneResponse
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientResponseException
import java.io.IOException
import java.time.Duration

/** AI 서비스 `/v1/voice/clones`로 음색을 만들고 지운다 (ADR 0015). 일반 오류 분기는 AiServiceClient가 맡는다. */
@Component
class AiVoiceCloneClient(
    private val aiServiceClient: AiServiceClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 합성에 쓸 voiceId를 돌려준다. AI 서비스가 샘플 문제(재시도 불가 4xx)로 거절하면 422를 던진다. */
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
                try {
                    it
                        .post()
                        .uri("/v1/voice/clones")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(body)
                        .retrieve()
                        .body(VoiceCloneResponse::class.java)
                } catch (e: RestClientResponseException) {
                    val problem = runCatching { e.getResponseBodyAs(Problem::class.java) }.getOrNull()
                    if (isSampleRejection(e.statusCode.value(), problem)) {
                        log.warn(
                            "AI voice clone sample rejected status={} code={} detail={}",
                            e.statusCode.value(),
                            problem?.code,
                            problem?.detail,
                        )
                        throw ExpectedException(
                            "음성 샘플로 음색을 만들 수 없습니다. 조용한 곳에서 10초 이상(권장 1~2분) 다시 녹음해 주세요.",
                            HttpStatus.UNPROCESSABLE_ENTITY,
                        )
                    }
                    throw e
                }
            }
        return response?.voiceId?.takeIf { it.isNotBlank() }
            ?: throw ExpectedException("음색 처리에 실패했습니다. 잠시 후 다시 시도해 주세요.", HttpStatus.BAD_GATEWAY)
    }

    /** 이미 없는 음색도 AI 서비스가 204로 답한다. 탈퇴한 회원의 음색도 지우므로 회원 ID를 보내지 않는다. */
    fun deleteVoice(voiceId: String) {
        aiServiceClient.call(userId = null, readTimeout = DELETE_READ_TIMEOUT) {
            try {
                it
                    .delete()
                    .uri("/v1/voice/clones/{voiceId}", voiceId)
                    .retrieve()
                    .toBodilessEntity()
            } catch (e: ResourceAccessException) {
                // 원래 메시지에는 음색 ID가 든 주소가 있어 로그에 남지 않게 바꾼다. 원인은 그대로 둬 503·504를 구분한다.
                throw ResourceAccessException("I/O error on voice deletion", e.cause as? IOException)
            }
        }
    }

    private fun isSampleRejection(
        status: Int,
        problem: Problem?,
    ): Boolean = status in 400..499 && status !in NON_SAMPLE_CLIENT_ERRORS && problem?.retryable != true

    private companion object {
        // 실패하면 나중에 다시 지우므로 삭제·탈퇴 요청이 오래 기다리지 않게 한다.
        val DELETE_READ_TIMEOUT: Duration = Duration.ofSeconds(10)

        // 401·403은 서버-AI 인증/권한 설정 오류(502), 429는 요청 한도 초과(503)로 AiServiceClient가 처리한다.
        val NON_SAMPLE_CLIENT_ERRORS = setOf(401, 403, 429)
    }
}
