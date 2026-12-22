package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.voice.AiSpeechClient
import com.cklob.momishere.domain.auth.AuthService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.auth.MemberWithdrawalStartedEvent
import com.cklob.momishere.domain.auth.MemberWithdrawnEvent
import com.cklob.momishere.domain.connect.ConnectionRepository
import com.cklob.momishere.domain.consent.ConsentRevocationCommittedEvent
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VoiceCloneServiceImplTest {
    private val voiceCloneRepository = mock(VoiceCloneRepository::class.java)
    private val aiVoiceCloneClient = mock(AiVoiceCloneClient::class.java)
    private val aiSpeechClient = mock(AiSpeechClient::class.java)
    private val consentService = mock(ConsentService::class.java)
    private val connectionRepository = mock(ConnectionRepository::class.java)
    private val authService = mock(AuthService::class.java)
    private val chatService = mock(ChatService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }
    private val voiceCloneSynthesisRepository = mock(VoiceCloneSynthesisRepository::class.java)
    private val service =
        VoiceCloneServiceImpl(
            voiceCloneRepository = voiceCloneRepository,
            aiVoiceCloneClient = aiVoiceCloneClient,
            aiSpeechClient = aiSpeechClient,
            consentService = consentService,
            connectionRepository = connectionRepository,
            authService = authService,
            chatService = chatService,
            memberService = memberService,
            voiceCloneSynthesisRepository = voiceCloneSynthesisRepository,
            rateLimit = VoiceCloneRateLimitProperties(),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
        )

    @Test
    fun `본인 음색을 삭제하면 DB 행을 지우고 공급자 음성 삭제를 호출한다`() {
        val voiceClone = VoiceClone(memberId = 20L, providerVoiceId = "voice_abc", id = 1L)
        given(voiceCloneRepository.findByMemberId(20L)).willReturn(voiceClone)

        service.delete(20L)

        verify(voiceCloneRepository).delete(voiceClone)
        verify(aiVoiceCloneClient).deleteVoice(20L, "voice_abc")
    }

    @Test
    fun `등록된 음색이 없을 때 삭제해도 예외 없이 멱등하게 끝난다`() {
        given(voiceCloneRepository.findByMemberId(20L)).willReturn(null)

        service.delete(20L)

        verify(voiceCloneRepository, never()).delete(any(VoiceClone::class.java))
        verify(aiVoiceCloneClient, never()).deleteVoice(anyLong(), anyString())
    }

    @Test
    fun `공급자 음성 삭제가 실패하면 DB 행을 남기고 던져 다시 지울 수 있다`() {
        val voiceClone = givenUndeletableVoice()

        val e = assertFailsWith<ExpectedException> { service.delete(20L) }

        assertEquals(HttpStatus.BAD_GATEWAY, e.status)
        verify(voiceCloneRepository, never()).delete(voiceClone)
    }

    @Test
    fun `동의 철회 뒤 공급자 음성 삭제가 실패하면 던지지 않고 DB 행을 남긴다`() {
        val voiceClone = givenUndeletableVoice()

        service.onConsentRevocationCommitted(ConsentRevocationCommittedEvent(20L, ConsentType.VOICE_CLONE))

        verify(aiVoiceCloneClient).deleteVoice(20L, "voice_fail")
        verify(voiceCloneRepository, never()).delete(voiceClone)
    }

    @Test
    fun `음성 클로닝이 아닌 동의를 철회하면 음색을 지우지 않는다`() {
        service.onConsentRevocationCommitted(ConsentRevocationCommittedEvent(20L, ConsentType.VOICE))

        verifyNoInteractions(voiceCloneRepository, aiVoiceCloneClient)
    }

    @Test
    fun `공급자 음성을 지우는 사이 새로 등록한 음색은 지우지 않는다`() {
        val old = VoiceClone(memberId = 20L, providerVoiceId = "voice_old", id = 1L)
        val new = VoiceClone(memberId = 20L, providerVoiceId = "voice_new", id = 2L)
        given(voiceCloneRepository.findByMemberId(20L)).willReturn(old, new)

        service.delete(20L)

        verify(aiVoiceCloneClient).deleteVoice(20L, "voice_old")
        verify(voiceCloneRepository, never()).delete(any(VoiceClone::class.java))
    }

    @Test
    fun `회원 탈퇴를 시작하면 본인 음색을 삭제하고 실패하면 던져 탈퇴를 막는다`() {
        givenUndeletableVoice()

        assertFailsWith<ExpectedException> { service.onMemberWithdrawalStarted(MemberWithdrawalStartedEvent(memberId = 20L)) }

        verify(aiVoiceCloneClient).deleteVoice(20L, "voice_fail")
    }

    @Test
    fun `회원 행을 지우기 전에 음색이 남아 있으면 503으로 탈퇴를 되돌린다`() {
        service.onMemberWithdrawn(MemberWithdrawnEvent(memberId = 20L))

        given(voiceCloneRepository.findByMemberId(20L)).willReturn(VoiceClone(memberId = 20L, providerVoiceId = "voice_late", id = 3L))
        val e = assertFailsWith<ExpectedException> { service.onMemberWithdrawn(MemberWithdrawnEvent(memberId = 20L)) }

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.status)
    }

    private fun givenUndeletableVoice(): VoiceClone {
        val voiceClone = VoiceClone(memberId = 20L, providerVoiceId = "voice_fail", id = 2L)
        given(voiceCloneRepository.findByMemberId(20L)).willReturn(voiceClone)
        willThrow(ExpectedException("AI 서비스 오류", HttpStatus.BAD_GATEWAY))
            .given(aiVoiceCloneClient)
            .deleteVoice(20L, "voice_fail")
        return voiceClone
    }

    @Test
    fun `내 음색 삭제 컨트롤러는 본인 memberId로 삭제하고 204를 돌려준다`() {
        val mockService = mock(VoiceCloneService::class.java)
        val controller = VoiceCloneController(mockService)

        val response = controller.delete(memberId = 20L)

        verify(mockService).delete(20L)
        assertEquals(HttpStatus.NO_CONTENT, response.statusCode)
    }
}
