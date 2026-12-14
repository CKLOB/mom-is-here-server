package com.cklob.momishere.domain.fridge

import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.apis.FridgeApi
import com.cklob.momishere.global.exception.ExpectedException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.nio.file.Files

/**
 * 사진을 AI 서비스 `/v1/fridge`로 보내 재료 후보를 받는다 (docs/adr/0015).
 * 생성 클라이언트가 파일만 받아서 임시 파일을 쓰고 호출 직후 지운다. 사진은 남기지 않는다 (docs/adr/0005).
 * AI 서비스가 실패하면 빈 목록을 돌려준다. 사용자가 재료를 직접 입력할 수 있다.
 */
@Component
class AiIngredientVisionAnalyzer(
    private val aiServiceClient: AiServiceClient,
) : IngredientVisionAnalyzer {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun analyze(
        memberId: Long,
        image: ByteArray,
    ): List<String> {
        val file = Files.createTempFile("fridge-", imageExtension(image)).toFile()
        return try {
            file.writeBytes(image)
            aiServiceClient.call(memberId) { FridgeApi(it).recognizeV1FridgePost(file) }.ingredients.map { it.name }
        } catch (e: ExpectedException) {
            log.warn("Fridge recognition skipped: {}", e.message)
            emptyList()
        } finally {
            file.delete()
        }
    }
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
