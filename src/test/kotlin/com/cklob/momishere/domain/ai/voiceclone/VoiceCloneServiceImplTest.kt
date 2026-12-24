package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.chat.FindAiAnswerReqDto
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.voice.AiSpeechClient
import com.cklob.momishere.domain.auth.AuthService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.Connection
import com.cklob.momishere.domain.connect.ConnectionRepository
import com.cklob.momishere.domain.connect.RelationType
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
    private val cloneService = mock(CloneService::class.java)
    private val connectionRepository = mock(ConnectionRepository::class.java)
    private val authService = mock(AuthService::class.java)
    private val chatService = mock(ChatService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }
    private val voiceCloneSynthesisRepository = mock(VoiceCloneSynthesisRepository::class.java)
    private val pending = mutableSetOf<VoiceDeletion>()
    private val voiceDeletionRepository =
        mock(VoiceDeletionRepository::class.java) {
            when (it.method.name) {
                "save" -> it.getArgument<VoiceDeletion>(0).also(pending::add)
                "delete" -> null.also { _ -> pending.remove(it.getArgument(0)) }
                "existsByProviderVoiceId" -> pending.any { row -> row.providerVoiceId == it.getArgument(0) }
                else -> null
            }
        }
    private val service =
        VoiceCloneServiceImpl(
            voiceCloneRepository = voiceCloneRepository,
            aiVoiceCloneClient = aiVoiceCloneClient,
            aiSpeechClient = aiSpeechClient,
            consentService = consentService,
            cloneService = cloneService,
            connectionRepository = connectionRepository,
            authService = authService,
            chatService = chatService,
            memberService = memberService,
            voiceCloneSynthesisRepository = voiceCloneSynthesisRepository,
            rateLimit = VoiceCloneRateLimitProperties(),
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            voiceDeletionRepository = voiceDeletionRepository,
            voiceDeletionWorker = VoiceDeletionWorker(voiceCloneRepository, voiceDeletionRepository, aiVoiceCloneClient),
        )

    @Test
    fun `본인 음색을 삭제하면 DB 행을 지우고 공급자 음성 삭제를 호출한다`() {
        val voiceClone = VoiceClone(memberId = 20L, providerVoiceId = "voice_abc", id = 1L)
        given(voiceCloneRepository.findByMemberId(20L)).willReturn(voiceClone)

        service.delete(20L)

        verify(voiceCloneRepository).delete(voiceClone)
        verify(aiVoiceCloneClient).deleteVoice("voice_abc")
        assertEquals(emptySet(), pending)
    }

    @Test
    fun `등록했거나 삭제를 기다리는 음색만 회원의 음색으로 본다`() {
        given(voiceCloneRepository.existsByProviderVoiceId("registered")).willReturn(true)
        pending += VoiceDeletion(providerVoiceId = "revoked")

        assertEquals(listOf(true, true, false), listOf("registered", "revoked", "default").map(service::isRegisteredVoice))
    }

    @Test
    fun `등록된 음색이 없을 때 삭제해도 예외 없이 멱등하게 끝난다`() {
        given(voiceCloneRepository.findByMemberId(20L)).willReturn(null)

        service.delete(20L)

        verify(voiceCloneRepository, never()).delete(any(VoiceClone::class.java))
        verify(aiVoiceCloneClient, never()).deleteVoice(anyString())
    }

    @Test
    fun `공급자 음성 삭제가 실패해도 던지지 않고 DB 행을 지우고 삭제 대기 행을 남긴다`() {
        val voiceClone = VoiceClone(memberId = 20L, providerVoiceId = "voice_fail", id = 2L)
        given(voiceCloneRepository.findByMemberId(20L)).willReturn(voiceClone)
        willThrow(ExpectedException("AI 서비스 오류", HttpStatus.BAD_GATEWAY)).given(aiVoiceCloneClient).deleteVoice("voice_fail")

        service.delete(20L)

        verify(voiceCloneRepository).delete(voiceClone)
        assertEquals(listOf("voice_fail"), pending.map { it.providerVoiceId })
    }

    @Test
    fun `내 음색 삭제 컨트롤러는 본인 memberId로 삭제하고 204를 돌려준다`() {
        val mockService = mock(VoiceCloneService::class.java)
        val controller = VoiceCloneController(mockService)

        val response = controller.delete(memberId = 20L)

        verify(mockService).delete(20L)
        assertEquals(HttpStatus.NO_CONTENT, response.statusCode)
    }

    @Test
    fun `부모가 클론을 끄면 자녀의 통화와 답변 읽기에 그 부모의 음색을 쓰지 않는다`() {
        given(voiceCloneRepository.findByMemberId(20L)).willReturn(VoiceClone(memberId = 20L, providerVoiceId = "voice_abc", id = 1L))
        given(consentService.isAgreed(20L, ConsentType.VOICE_CLONE)).willReturn(true)
        given(
            connectionRepository.findByMemberLowIdAndMemberHighId(10L, 20L),
        ).willReturn(Connection(10L, 20L, RelationType.PARENT, parentMemberId = 20L))
        given(chatService.findAiAnswer(FindAiAnswerReqDto(10L, 5L))).willReturn("밥 먹어라")
        given(aiSpeechClient.synthesize(10L, "밥 먹어라", null)).willReturn(byteArrayOf(1))
        assertEquals("voice_abc", service.findCallVoiceId(10L, 20L))

        given(cloneService.findPausedParentIds(10L)).willReturn(setOf(20L))

        assertEquals(null, service.findCallVoiceId(10L, 20L))
        assertEquals(VoiceSource.DEFAULT, service.synthesize(SynthesizeClonedSpeechReqDto(10L, 20L, null, 5L)).source)
        // 본인은 자기 음색을 계속 들을 수 있다.
        assertEquals("voice_abc", service.findCallVoiceId(20L, 20L))
    }

    @Test
    fun `저장한 음성을 지울지 알 수 있게 음색을 쓸 수 있는지 알려 주고 횟수는 세지 않는다`() {
        val clone = VoiceClone(memberId = 20L, providerVoiceId = "voice_abc", id = 1L)
        given(voiceCloneRepository.findByMemberId(20L)).willReturn(clone)
        given(consentService.isAgreed(20L, ConsentType.VOICE_CLONE)).willReturn(true)
        val connection = Connection(10L, 20L, RelationType.PARENT, parentMemberId = 20L)
        given(connectionRepository.findByMemberLowIdAndMemberHighId(10L, 20L)).willReturn(connection)
        val unusable = VoiceCloneUsageResDto(usable = false, createdAt = null)

        assertEquals(VoiceCloneUsageResDto(usable = true, createdAt = clone.createdAt), service.findUsage(10L, 20L))

        given(cloneService.findPausedParentIds(10L)).willReturn(setOf(20L))
        assertEquals(unusable, service.findUsage(10L, 20L))

        given(cloneService.findPausedParentIds(10L)).willReturn(emptySet())
        given(consentService.isAgreed(20L, ConsentType.VOICE_CLONE)).willReturn(false)
        assertEquals(unusable, service.findUsage(10L, 20L))
        assertEquals(null, service.findCallVoiceId(10L, 20L))

        // 연결을 끊었거나 소유자가 탈퇴했다.
        given(connectionRepository.findByMemberLowIdAndMemberHighId(10L, 20L)).willReturn(null)
        assertEquals(HttpStatus.FORBIDDEN, assertFailsWith<ExpectedException> { service.findUsage(10L, 20L) }.status)
        verifyNoInteractions(voiceCloneSynthesisRepository, aiSpeechClient)
    }
}
