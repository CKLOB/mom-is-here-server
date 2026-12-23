package com.cklob.momishere.domain.fridge

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.FridgeResponse
import com.cklob.momishere.global.ai.client.models.IngredientCandidate
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap

/**
 * 사진을 AI 서비스 `/v1/fridge`로 보내 재료 후보를 받는다 (docs/adr/0015).
 * 사진은 메모리 바이트로만 전송하고 디스크에 남기지 않는다 (docs/adr/0005).
 * AI 서비스가 실패하면 null을 돌려준다. 사용자가 재료를 직접 입력할 수 있다.
 */
@Component
class AiIngredientVisionAnalyzer(
    private val aiServiceClient: AiServiceClient,
) : IngredientVisionAnalyzer {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun analyze(
        memberId: Long,
        image: ByteArray,
        language: MemberLanguage,
    ): List<IngredientCandidate>? {
        val ext = imageExtension(image)
        val filePart =
            HttpEntity(
                object : ByteArrayResource(image) {
                    override fun getFilename() = "fridge$ext"
                },
                HttpHeaders().apply { contentType = imageMediaType(ext) },
            )
        val body =
            LinkedMultiValueMap<String, Any>().apply {
                add("image", filePart)
                add("language", language.code)
            }
        return try {
            aiServiceClient
                .call(memberId) {
                    it
                        .post()
                        .uri("/v1/fridge")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(body)
                        .retrieve()
                        .body(FridgeResponse::class.java)
                }?.ingredients
        } catch (e: ExpectedException) {
            log.warn("Fridge recognition skipped: {}", e.message)
            null
        }
    }
}

private fun imageMediaType(ext: String): MediaType =
    when (ext) {
        ".png" -> MediaType.IMAGE_PNG
        ".gif" -> MediaType.IMAGE_GIF
        ".webp" -> MediaType.parseMediaType("image/webp")
        else -> MediaType.IMAGE_JPEG
    }

/** AI 서비스는 JPEG·PNG·GIF·WebP만 받는다. 매직 바이트로 확장자를 고르고 모르면 jpg로 둔다. */
internal fun imageExtension(image: ByteArray): String {
    fun starts(vararg b: Int) = image.size >= b.size && b.indices.all { image[it] == b[it].toByte() }
    return when {
        starts(0x89, 0x50, 0x4E, 0x47) -> ".png"
        starts(0x47, 0x49, 0x46) -> ".gif"
        starts(0x52, 0x49, 0x46, 0x46) && image.size >= 12 && image.copyOfRange(8, 12).decodeToString() == "WEBP" -> ".webp"
        else -> ".jpg"
    }
}
