package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.domain.ai.call.CallPersona
import com.cklob.momishere.domain.auth.MemberService
import org.mockito.Mockito.mock
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class DefaultVoiceTest {
    private val momWarm =
        DefaultVoiceOption(
            key = "mom-warm",
            persona = CallPersona.MOM,
            name = "포근한 목소리",
            voiceId = "MomWarm1",
            previewUrl = "https://cdn.test/mom-warm.mp3",
        )
    private val dadCalm =
        DefaultVoiceOption(key = "dad-calm", persona = CallPersona.DAD, name = "차분한 목소리", voiceId = "DadCalm1", previewUrl = "")

    private fun service(vararg options: DefaultVoiceOption) =
        VoiceServiceImpl(mock(AiSpeechClient::class.java), mock(MemberService::class.java), DefaultVoiceProperties(options.toList()))

    @Test
    fun `관계에 맞는 기본 목소리만 미리 듣기 주소와 함께 돌려준다`() {
        val service = service(momWarm, dadCalm)

        val momVoice = DefaultVoiceResDto("mom-warm", CallPersona.MOM, "포근한 목소리", "https://cdn.test/mom-warm.mp3")
        assertEquals(listOf(momVoice), service.listDefaultVoices("엄마"))
        assertEquals(listOf(momVoice), service.listDefaultVoices("할머니"))
        assertEquals(listOf("dad-calm"), service.listDefaultVoices("할아버지").map { it.key })
        assertNull(service.listDefaultVoices("아빠").single().previewUrl)
        assertEquals(listOf("mom-warm", "dad-calm"), service.listDefaultVoices(null).map { it.key })
    }

    @Test
    fun `공급자 음성 ID는 응답에 없다`() {
        assertFalse(service(momWarm).listDefaultVoices(null).toString().contains("MomWarm1"))
    }

    @Test
    fun `설정이 비어 있으면 고를 목소리가 없다`() {
        assertEquals(emptyList(), service().listDefaultVoices("엄마"))
    }

    @Test
    fun `잘못된 설정은 서버를 시작할 때 막는다`() {
        listOf(
            momWarm.copy(key = "엄마"),
            momWarm.copy(key = ""),
            momWarm.copy(name = " "),
            momWarm.copy(voiceId = "../x"),
            momWarm.copy(previewUrl = "http://cdn.test/a.mp3"),
        ).forEach { assertFailsWith<IllegalArgumentException>(it.toString()) { DefaultVoiceProperties(listOf(it)) } }
        assertFailsWith<IllegalArgumentException> { DefaultVoiceProperties(listOf(momWarm, dadCalm.copy(key = "mom-warm"))) }
    }

    @Test
    fun `환경 변수로 목소리를 더한다`() {
        val environment =
            StandardEnvironment().apply {
                propertySources.addFirst(
                    SystemEnvironmentPropertySource(
                        "test-systemEnvironment",
                        mapOf(
                            "AI_VOICE_OPTIONS_0_KEY" to "mom-warm",
                            "AI_VOICE_OPTIONS_0_PERSONA" to "MOM",
                            "AI_VOICE_OPTIONS_0_NAME" to "포근한 목소리",
                            "AI_VOICE_OPTIONS_0_VOICEID" to "MomWarm1",
                            "AI_VOICE_OPTIONS_0_PREVIEWURL" to "https://cdn.test/mom-warm.mp3",
                        ),
                    ),
                )
            }
        ConfigurationPropertySources.attach(environment)

        assertEquals(
            momWarm,
            Binder
                .get(environment)
                .bind("ai.voice", DefaultVoiceProperties::class.java)
                .get()
                .find("mom-warm"),
        )
    }
}
