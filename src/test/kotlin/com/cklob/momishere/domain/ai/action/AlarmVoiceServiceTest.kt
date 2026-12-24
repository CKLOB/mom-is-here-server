package com.cklob.momishere.domain.ai.action

import com.cklob.momishere.domain.ai.call.AiCallService
import com.cklob.momishere.domain.ai.voice.AiSpeechClient
import com.cklob.momishere.domain.ai.voiceclone.VoiceSource
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.global.ai.CallVoice
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.HttpStatus
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

private const val ME = 1L
private const val OWNER = 20L
private const val ALARM = 7L

/** 맞춘 알람에 쓸 깨우는 말 (#301). */
class AlarmVoiceServiceTest {
    private val aiActionService = mock(AiActionService::class.java)
    private val aiCallService = mock(AiCallService::class.java)
    private val aiSpeechClient = mock(AiSpeechClient::class.java)
    private val memberService = mock(MemberService::class.java)
    private val service = AlarmVoiceService(aiActionService, aiCallService, aiSpeechClient, memberService)

    @Test
    fun `고른 음색과 회원 언어로 정해 둔 문장을 읽는다`() {
        given(aiCallService.findVoice(ME, OWNER, null)).willReturn(CallVoice("ParentVoice1", VoiceSource.CLONED))
        MemberLanguage.entries.forEach { language ->
            given(memberService.findLanguage(ME)).willReturn(language)
            given(aiSpeechClient.synthesize(ME, wakeUpText(language, ALARM), "ParentVoice1", language))
                .willReturn(byteArrayOf(language.ordinal.toByte()))

            val speech = service.synthesize(ME, ALARM, AlarmVoiceReqDto(voiceOwnerId = OWNER))

            assertEquals(VoiceSource.CLONED, speech.source)
            assertContentEquals(byteArrayOf(language.ordinal.toByte()), speech.audio)
        }
    }

    @Test
    fun `쓸 음색이 없으면 기본 음성으로 읽는다`() {
        given(memberService.findLanguage(ME)).willReturn(MemberLanguage.KO)
        given(aiSpeechClient.synthesize(ME, wakeUpText(MemberLanguage.KO, ALARM), null)).willReturn(byteArrayOf(1))

        assertEquals(VoiceSource.DEFAULT, service.synthesize(ME, ALARM, AlarmVoiceReqDto()).source)
    }

    @Test
    fun `내 알람이 아니면 음색 횟수를 쓰지도 합성하지도 않는다`() {
        given(aiActionService.requireAlarm(ME, ALARM)).willThrow(ExpectedException("없음", HttpStatus.NOT_FOUND))

        assertFailsWith<ExpectedException> { service.synthesize(ME, ALARM, AlarmVoiceReqDto(voiceOwnerId = OWNER)) }

        verifyNoInteractions(aiCallService, aiSpeechClient)
    }

    @Test
    fun `음색을 쓸 수 없거나 하루 한도를 넘으면 합성하지 않는다`() {
        val statuses = listOf(HttpStatus.FORBIDDEN, HttpStatus.TOO_MANY_REQUESTS)
        given(aiCallService.findVoice(ME, OWNER, null)).willThrow(*statuses.map { ExpectedException("안 됨", it) }.toTypedArray())

        statuses.forEach { status ->
            val failure = assertFailsWith<ExpectedException> { service.synthesize(ME, ALARM, AlarmVoiceReqDto(voiceOwnerId = OWNER)) }

            assertEquals(status, failure.status)
        }
        verifyNoInteractions(aiSpeechClient)
    }

    @Test
    fun `같은 알람은 같은 문장이고 문장에는 시각이나 누구인지가 없다`() {
        MemberLanguage.entries.forEach { language ->
            val texts = (1L..30L).map { wakeUpText(language, it) }

            assertEquals(texts, (1L..30L).map { wakeUpText(language, it) })
            assertEquals(3, texts.toSet().size)
            // 회의나 약속 알람일 수도 있고, 어떤 목소리가 읽을지도 모른다.
            val banned = Regex("[0-9]|아침|엄마|아빠|morning|mom|dad|朝|お母さん|お父さん", RegexOption.IGNORE_CASE)
            texts.forEach { assertFalse(banned.containsMatchIn(it), it) }
        }
    }
}
