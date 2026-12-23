package com.cklob.momishere.domain.ai.voiceclone

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.ai.clone.CloneService
import com.cklob.momishere.domain.ai.voice.AiSpeechClient
import com.cklob.momishere.domain.ai.voice.AudioFile
import com.cklob.momishere.domain.auth.AuthService
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.auth.oauth.OAuthProvider
import com.cklob.momishere.domain.connect.ConnectionRepository
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.TxState
import com.cklob.momishere.global.currentTxState
import com.cklob.momishere.global.exception.ExpectedException
import com.cklob.momishere.global.transactionalProxy
import org.mockito.Mockito.mock
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 음색 등록: AI 호출은 트랜잭션 밖, 저장은 쓰기 트랜잭션. 저장하지 못한 공급자 음색은 반드시 지운다. */
class VoiceCloneRegisterTest {
    private val calls = mutableListOf<Pair<String, TxState>>()
    private var agreed = true
    private var existing: VoiceClone? = null
    private var onCreateVoice: () -> Unit = {}
    private var onSave: () -> Unit = {}
    private var onDeleteVoice: () -> Unit = {}
    private val pending = mutableListOf<String>()

    private val repository =
        mock(VoiceCloneRepository::class.java) { invocation ->
            calls += invocation.method.name to currentTxState()
            when (invocation.method.name) {
                "findByMemberId" -> existing
                "save" -> {
                    onSave()
                    invocation.getArgument<Any>(0)
                }
                else -> null
            }
        }
    private val aiVoiceCloneClient =
        mock(AiVoiceCloneClient::class.java) { invocation ->
            calls += invocation.method.name to currentTxState()
            if (invocation.method.name == "createVoice") {
                onCreateVoice()
                "voice_new"
            } else {
                assertEquals("voice_new", invocation.getArgument(0))
                onDeleteVoice()
                null
            }
        }
    private val voiceDeletionRepository =
        mock(VoiceDeletionRepository::class.java) { invocation ->
            calls += "pending.${invocation.method.name}" to currentTxState()
            if (invocation.method.name == "save") pending += invocation.getArgument<VoiceDeletion>(0).providerVoiceId
            invocation.getArgument<Any>(0).takeIf { invocation.method.name == "save" }
        }
    private val consentService =
        mock(ConsentService::class.java) {
            if (!agreed) throw ExpectedException("동의가 필요합니다.", HttpStatus.FORBIDDEN)
            null
        }
    private val transactionManager = InMemoryTransactionManager()

    private fun service(saveTransactionManager: PlatformTransactionManager = transactionManager): VoiceCloneService =
        transactionalProxy<VoiceCloneService>(
            VoiceCloneServiceImpl(
                voiceCloneRepository = repository,
                aiVoiceCloneClient = aiVoiceCloneClient,
                aiSpeechClient = mock(AiSpeechClient::class.java),
                consentService = consentService,
                cloneService = mock(CloneService::class.java),
                connectionRepository = mock(ConnectionRepository::class.java),
                authService = mock(AuthService::class.java),
                chatService = mock(ChatService::class.java),
                memberService = mock(MemberService::class.java),
                voiceCloneSynthesisRepository = mock(VoiceCloneSynthesisRepository::class.java),
                rateLimit = VoiceCloneRateLimitProperties(),
                transactionTemplate = TransactionTemplate(saveTransactionManager),
                voiceDeletionRepository = voiceDeletionRepository,
                voiceDeletionWorker = VoiceDeletionWorker(repository, voiceDeletionRepository, aiVoiceCloneClient),
            ),
            transactionManager,
        )

    private val reqDto =
        RegisterVoiceCloneReqDto(
            memberId = 20L,
            sample = AudioFile(byteArrayOf(1), "sample.mp3", "audio/mpeg"),
            reauthProvider = OAuthProvider.GOOGLE,
            reauthIdToken = "token",
            birthDate = LocalDate.of(1970, 1, 1),
            selfVoiceConfirmed = true,
        )

    @Test
    fun `트랜잭션 없이 음색을 만들고 잠금·재조회·저장만 쓰기 트랜잭션에서 한다`() {
        assertTrue(service().register(reqDto).registered)

        assertEquals(
            listOf(
                "findByMemberId" to TxState.NONE,
                "createVoice" to TxState.NONE,
                "lockByMemberId" to TxState.WRITABLE,
                "findByMemberId" to TxState.WRITABLE,
                "save" to TxState.WRITABLE,
            ),
            calls,
        )
    }

    @Test
    fun `저장이 실패하면 만든 음색을 트랜잭션 밖에서 지우고 원래 예외를 던진다`() {
        onSave = { throw DataIntegrityViolationException("duplicate") }

        assertFailsWith<DataIntegrityViolationException> { service().register(reqDto) }

        assertEquals("deleteVoice" to TxState.NONE, calls.last())
    }

    @Test
    fun `저장 트랜잭션을 열지 못해도 만든 음색을 지운다`() {
        val broken =
            mock(PlatformTransactionManager::class.java) { throw CannotCreateTransactionException("pool exhausted") }

        assertFailsWith<CannotCreateTransactionException> { service(broken).register(reqDto) }

        assertEquals("deleteVoice" to TxState.NONE, calls.last())
    }

    @Test
    fun `커밋이 실패해도 만든 음색을 지운다`() {
        val broken =
            mock(PlatformTransactionManager::class.java) { invocation ->
                when (invocation.method.name) {
                    "getTransaction" -> SimpleTransactionStatus()
                    "commit" -> throw TransactionSystemException("commit failed")
                    else -> null
                }
            }

        assertFailsWith<TransactionSystemException> { service(broken).register(reqDto) }

        assertEquals("deleteVoice" to TxState.NONE, calls.last())
    }

    @Test
    fun `음색을 만드는 동안 동의를 철회했으면 저장하지 않고 음색을 지운다`() {
        onCreateVoice = { agreed = false }

        val e = assertFailsWith<ExpectedException> { service().register(reqDto) }

        assertEquals(HttpStatus.FORBIDDEN, e.status)
        assertEquals(0, calls.count { it.first == "save" })
        assertEquals("deleteVoice" to TxState.NONE, calls.last())
    }

    @Test
    fun `음색을 만드는 동안 다른 요청이 등록했으면 409로 끝내고 새 음색을 지운다`() {
        onCreateVoice = { existing = VoiceClone(memberId = 20L, providerVoiceId = "voice_other", id = 1L) }

        val e = assertFailsWith<ExpectedException> { service().register(reqDto) }

        assertEquals(HttpStatus.CONFLICT, e.status)
        assertEquals(0, calls.count { it.first == "save" })
        assertEquals("deleteVoice" to TxState.NONE, calls.last())
    }

    @Test
    fun `저장하지 못한 음색의 삭제까지 실패하면 삭제 대기 행을 남기고 원래 예외를 던진다`() {
        onSave = { throw DataIntegrityViolationException("duplicate") }
        onDeleteVoice = { throw ExpectedException("AI 서비스 오류", HttpStatus.SERVICE_UNAVAILABLE) }

        assertFailsWith<DataIntegrityViolationException> { service().register(reqDto) }

        assertEquals(listOf("voice_new"), pending)
    }

    @Test
    fun `삭제는 등록과 같은 잠금 안에서 DB 행을 지우고 대기 행을 남긴 뒤 트랜잭션 밖에서 공급자 음색을 지운다`() {
        existing = VoiceClone(memberId = 20L, providerVoiceId = "voice_new", id = 1L)

        service().delete(20L)

        assertEquals(
            listOf(
                "lockByMemberId" to TxState.WRITABLE,
                "findByMemberId" to TxState.WRITABLE,
                "delete" to TxState.WRITABLE,
                "pending.save" to TxState.WRITABLE,
                "deleteVoice" to TxState.NONE,
                "pending.delete" to TxState.NONE,
            ),
            calls,
        )
    }
}
