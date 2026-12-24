package com.cklob.momishere.domain.ai.voice

import com.cklob.momishere.domain.ai.call.CallPersona
import com.cklob.momishere.domain.ai.call.RelationGroup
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
    private val grandmaWarm =
        DefaultVoiceOption(
            key = "grandma-warm",
            persona = CallPersona.MOM,
            relation = RelationGroup.GRANDMA,
            name = "포근한 할머니 목소리",
            voiceId = "GrandmaWarm1",
        )
    private val grandpaSteady =
        DefaultVoiceOption(
            key = "grandpa-steady",
            persona = CallPersona.DAD,
            relation = RelationGroup.GRANDPA,
            name = "점잖은 할아버지 목소리",
            voiceId = "GrandpaSteady1",
        )

    private fun service(vararg options: DefaultVoiceOption) =
        VoiceServiceImpl(mock(AiSpeechClient::class.java), mock(MemberService::class.java), DefaultVoiceProperties(options.toList()))

    @Test
    fun `관계에 맞는 기본 목소리만 미리 듣기 주소와 함께 돌려준다`() {
        val service = service(momWarm, dadCalm)

        val momVoice = DefaultVoiceResDto("mom-warm", CallPersona.MOM, null, "포근한 목소리", "https://cdn.test/mom-warm.mp3")
        assertEquals(listOf(momVoice), service.listDefaultVoices("엄마"))
        assertEquals(listOf(momVoice), service.listDefaultVoices("할머니"))
        assertEquals(listOf("dad-calm"), service.listDefaultVoices("할아버지").map { it.key })
        assertNull(service.listDefaultVoices("아빠").single().previewUrl)
        assertEquals(listOf("mom-warm", "dad-calm"), service.listDefaultVoices(null).map { it.key })
    }

    @Test
    fun `그 관계로 나눠 둔 목소리가 있으면 그것만 주고, 없으면 지금처럼 엄마·아빠로 거른다`() {
        val service = service(momWarm, dadCalm, grandmaWarm, grandpaSteady)

        assertEquals(listOf("grandma-warm"), service.listDefaultVoices("할머니").map { it.key })
        assertEquals(listOf("grandma-warm"), service.listDefaultVoices("외할머니").map { it.key })
        assertEquals(listOf("grandpa-steady"), service.listDefaultVoices("할아버지").map { it.key })
        // 엄마를 고른 사람에게 할머니 목소리가 섞이지 않는다 - 나눠 둔 할머니 목소리를 빼고 엄마만 남는다
        assertEquals(listOf("mom-warm"), service.listDefaultVoices("엄마").map { it.key })
        // 형·오빠는 나눠 둔 목소리가 없으니 지금처럼 아빠 쪽으로 거르되, 할아버지 전용 목소리는 안 섞인다
        assertEquals(listOf("dad-calm"), service.listDefaultVoices("오빠").map { it.key })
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
    fun `relation은 persona와 같은 쪽이어야 한다`() {
        assertFailsWith<IllegalArgumentException> {
            DefaultVoiceProperties(listOf(momWarm.copy(relation = RelationGroup.GRANDPA)))
        }
        assertFailsWith<IllegalArgumentException> {
            DefaultVoiceProperties(listOf(dadCalm.copy(relation = RelationGroup.OLDER_SISTER)))
        }
        DefaultVoiceProperties(listOf(grandmaWarm, grandpaSteady)) // 맞는 쪽이면 통과한다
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
