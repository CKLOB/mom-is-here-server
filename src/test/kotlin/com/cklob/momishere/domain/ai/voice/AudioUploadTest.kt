package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AudioUploadTest {
    @Test
    fun `허용한 형식과 크기의 음성 파일은 통과한다`() {
        validateAudioUpload(size = 1024, contentType = "audio/mpeg")
        validateAudioUpload(size = MAX_AUDIO_BYTES, contentType = "audio/webm; codecs=opus")
        validateAudioUpload(size = 1, contentType = "AUDIO/M4A")
    }

    @Test
    fun `빈 파일은 400으로 거절한다`() {
        val e = assertFailsWith<ExpectedException> { validateAudioUpload(size = 0, contentType = "audio/wav") }

        assertEquals(HttpStatus.BAD_REQUEST, e.status)
    }

    @Test
    fun `크기 한도를 넘으면 413으로 거절한다`() {
        val e = assertFailsWith<ExpectedException> { validateAudioUpload(size = MAX_AUDIO_BYTES + 1, contentType = "audio/wav") }

        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, e.status)
    }

    @Test
    fun `음성이 아닌 형식이나 형식 없음은 415로 거절한다`() {
        listOf("image/png", "application/octet-stream", "audio/", null, "").forEach { type ->
            val e = assertFailsWith<ExpectedException>(type.toString()) { validateAudioUpload(size = 10, contentType = type) }
            assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, e.status)
        }
    }
}
