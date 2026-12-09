package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.voice.AudioFile
import com.cklob.momishere.global.exception.ExpectedException
import org.hamcrest.Matchers.containsString
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ElevenLabsVoiceCloneClientTest {
    private val builder = RestClient.builder().baseUrl("https://api.elevenlabs.test")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val properties = ElevenLabsProperties(apiKey = "test-key", ttsModel = "tts-model")
    private val client = ElevenLabsVoiceCloneClient(builder.build(), properties)
    private val sample = AudioFile(bytes = byteArrayOf(1, 2, 3), filename = "sample.m4a", contentType = "audio/m4a")

    @Test
    fun `음성 샘플로 음색을 만들고 voice_id를 돌려준다`() {
        server
            .expect(requestTo("https://api.elevenlabs.test/v1/voices/add"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.MULTIPART_FORM_DATA))
            .andExpect(content().string(containsString("name=\"files\"")))
            .andExpect(content().string(containsString("member-7")))
            .andRespond(withSuccess("""{"voice_id":"v-123","requires_verification":false}""", MediaType.APPLICATION_JSON))

        assertEquals("v-123", client.createVoice("member-7", sample))
        server.verify()
    }

    @Test
    fun `등록한 음색으로 텍스트를 합성한다`() {
        server
            .expect(requestTo("https://api.elevenlabs.test/v1/text-to-speech/v-123?output_format=mp3_44100_128"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.text").value("밥은 먹었니?"))
            .andExpect(jsonPath("$.model_id").value("tts-model"))
            .andRespond(withSuccess(byteArrayOf(9, 8, 7), MediaType.parseMediaType("audio/mpeg")))

        assertContentEquals(byteArrayOf(9, 8, 7), client.synthesize("v-123", "밥은 먹었니?"))
        server.verify()
    }

    @Test
    fun `음색을 삭제한다`() {
        server
            .expect(requestTo("https://api.elevenlabs.test/v1/voices/v-123"))
            .andExpect(method(HttpMethod.DELETE))
            .andRespond(withSuccess())

        client.deleteVoice("v-123")
        server.verify()
    }

    @Test
    fun `이미 없는 음색을 삭제하면 성공으로 본다`() {
        server.expect(requestTo("https://api.elevenlabs.test/v1/voices/v-123")).andRespond(withStatus(HttpStatus.NOT_FOUND))

        client.deleteVoice("v-123")
        server.verify()
    }

    @Test
    fun `요청 한도 초과는 503으로 바꾼다`() {
        server.expect(requestTo("https://api.elevenlabs.test/v1/voices/add")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS))

        val e = assertFailsWith<ExpectedException> { client.createVoice("member-7", sample) }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
    }

    @Test
    fun `키가 없으면 공급자를 부르지 않고 503으로 응답한다`() {
        val noKey = ElevenLabsVoiceCloneClient(builder.build(), ElevenLabsProperties(apiKey = ""))

        val e = assertFailsWith<ExpectedException> { noKey.synthesize("v-123", "안녕") }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
    }
}
