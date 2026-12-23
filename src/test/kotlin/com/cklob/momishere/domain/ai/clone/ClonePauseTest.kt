package com.cklob.momishere.domain.ai.clone

import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.connect.ConnectService
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.domain.notification.NotificationService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.client.models.ProfileDraft
import com.cklob.momishere.global.ai.client.models.ProfileItem
import com.cklob.momishere.global.exception.ExpectedException
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val CHILD = 10L
private const val PARENT = 20L
private const val STRANGER = 99L

class ClonePauseTest {
    private val clones = mutableListOf<ParentClone>()
    private val answers = mutableListOf<CloneInterviewAnswer>()
    private val agreed = mutableSetOf(CHILD, PARENT)
    private var draft = profileDraft()
    private var duringAiCall: () -> Unit = {}
    private var aiCalls = 0

    private val parentCloneRepository =
        mock(ParentCloneRepository::class.java) {
            when (it.method.name) {
                "findById" -> Optional.ofNullable(clones.find { clone -> clone.id == it.arguments[0] })
                "findLockedById" -> clones.find { clone -> clone.id == it.arguments[0] }
                "findAllByChildIdAndParentId" ->
                    clones.filter { clone -> clone.childId == it.arguments[0] && clone.parentId == it.arguments[1] }
                "findAllByChildIdAndPausedAtIsNotNull" ->
                    clones.filter { clone -> clone.childId == it.arguments[0] && clone.pausedAt != null }
                else -> null
            }
        }
    private val answerRepository =
        mock(CloneInterviewAnswerRepository::class.java) {
            when (it.method.name) {
                "findAllByCloneIdOrderByQuestionNoAsc" -> answers.sortedBy { answer -> answer.questionNo }
                "findByCloneIdAndQuestionNo" -> answers.find { answer -> answer.questionNo == it.arguments[1] }
                "save" -> it.getArgument<CloneInterviewAnswer>(0).also(answers::add)
                "deleteAllByCloneId" -> null.also { _ -> answers.clear() }
                else -> null
            }
        }
    private val connectService = mock(ConnectService::class.java)
    private val consentService =
        mock(ConsentService::class.java) {
            val isAgreed = it.arguments[0] in agreed && it.arguments[1] == ConsentType.CLONE
            when (it.method.name) {
                "isAgreed" -> isAgreed
                "requireAgreed" -> if (isAgreed) null else throw ExpectedException("동의하지 않았습니다.", HttpStatus.FORBIDDEN)
                else -> null
            }
        }
    private val aiServiceClient =
        mock(AiServiceClient::class.java) {
            aiCalls++
            duringAiCall()
            draft
        }
    private val notificationService = mock(NotificationService::class.java)
    private val memberService = mock(MemberService::class.java)
    private val service: CloneService =
        CloneServiceImpl(
            parentCloneRepository = parentCloneRepository,
            cloneInterviewAnswerRepository = answerRepository,
            connectService = connectService,
            consentService = consentService,
            aiServiceClient = aiServiceClient,
            transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            notificationService = notificationService,
            memberService = memberService,
        )

    init {
        given(memberService.findLanguage(CHILD)).willReturn(MemberLanguage.KO)
        given(connectService.listConnections(CHILD)).willReturn(
            listOf(ConnectionResDto(5L, PARENT, RelationType.PARENT, canShareDaily = true, parentMemberId = PARENT)),
        )
    }

    @Test
    fun `부모가 끄면 클론을 쓸 수 없고 프로필과 답변은 그대로 남아 다시 켜면 돌아온다`() {
        val clone = activeClone()

        val paused = setEnabled(false)

        assertFalse(paused.enabled)
        assertEquals(CloneStatus.ACTIVE, paused.status)
        assertNull(service.findUsableClone(FindUsableProfileReqDto(CHILD, 1L)))
        assertEquals(emptyList(), service.findUsableProfile(FindUsableProfileReqDto(CHILD, 1L)))
        assertEquals(setOf(PARENT), service.findPausedParentIds(CHILD))
        assertEquals(1, clone.approvedProfile.size)
        assertEquals(1, answers.size)

        assertTrue(setEnabled(true).enabled)
        assertEquals(listOf("수건은 따로"), service.findUsableProfile(FindUsableProfileReqDto(CHILD, 1L)).map { it.quote })
        assertEquals(emptySet(), service.findPausedParentIds(CHILD))
    }

    @Test
    fun `이미 끈 클론을 다시 꺼도 끈 시각은 그대로다`() {
        val clone = activeClone()
        setEnabled(false)
        val pausedAt = clone.pausedAt

        setEnabled(false)

        assertEquals(pausedAt, clone.pausedAt)
    }

    @Test
    fun `자녀와 다른 회원은 끄거나 켜거나 답하거나 승인할 수 없다`() {
        val clone = activeClone()
        clone.draftProfile = listOf(item(2, "밥은 묵었나", 8))

        for ((memberId, status) in listOf(CHILD to HttpStatus.FORBIDDEN, STRANGER to HttpStatus.NOT_FOUND)) {
            listOf<() -> Unit>(
                { service.setEnabled(SetCloneEnabledReqDto(memberId, 1L, false)) },
                { service.answer(AnswerInterviewReqDto(memberId, 1L, 8, "답")) },
                { service.generateProfile(CloneTargetReqDto(memberId, 1L)) },
                { service.approve(ApproveProfileReqDto(memberId, 1L, listOf(2))) },
            ).forEach { assertEquals(status, assertFailsWith<ExpectedException> { it() }.status) }
        }

        assertNull(clone.pausedAt)
        assertEquals(1, clone.approvedProfile.size)
        assertEquals(0, aiCalls)
    }

    @Test
    fun `활성화하지 않은 클론은 끄거나 켤 수 없다`() {
        (CloneStatus.entries - CloneStatus.ACTIVE).forEach {
            clones.clear()
            clones += ParentClone(CHILD, PARENT, ParentLabel.MOM, status = it, id = 1L)

            assertEquals(HttpStatus.CONFLICT, assertFailsWith<ExpectedException> { setEnabled(false) }.status)
        }
    }

    @Test
    fun `자녀가 꺼 둔 클론을 해제하고 다시 요청해도 부모가 새 클론을 승인하거나 켜기 전에는 꺼져 있다`() {
        activeClone()
        setEnabled(false)
        service.release(CloneTargetReqDto(CHILD, 1L))
        val renewed =
            ParentClone(CHILD, PARENT, ParentLabel.MOM, CloneStatus.REVIEWING, draftProfile = listOf(item(1, "밥은 묵었나", 8)), id = 2L)
        clones += renewed
        answers += answer(8, "밥은 묵었나")
        assertEquals(setOf(PARENT), service.findPausedParentIds(CHILD))

        assertTrue(setEnabled(true).enabled)
        assertEquals(emptySet(), service.findPausedParentIds(CHILD))

        clones.first().pausedAt = Instant.EPOCH
        service.approve(ApproveProfileReqDto(PARENT, 2L, listOf(1)))
        assertEquals(emptySet(), service.findPausedParentIds(CHILD))
    }

    @Test
    fun `켜져 있어도 두 사람 중 한 명이 동의를 철회했으면 쓰지 않고 켜기가 철회를 되돌리지 않는다`() {
        activeClone()
        for (revoked in listOf(CHILD, PARENT)) {
            agreed -= revoked
            setEnabled(true)
            assertNull(service.findUsableClone(FindUsableProfileReqDto(CHILD, 1L)))
            agreed += revoked
        }
    }

    @Test
    fun `활성 클론에 답을 더해 초안을 만들어도 부모가 승인하기 전에는 쓰지 않는다`() {
        val clone = activeClone()
        draft = profileDraft("밥은 묵었나", "수건은 따로")

        val interview = answer("밥은 묵었나")
        val generated = service.generateProfile(CloneTargetReqDto(PARENT, 1L))

        assertEquals(CloneStatus.ACTIVE, interview.status)
        assertEquals(listOf(8), interview.questions.filter { it.pending }.map { it.no })
        // 전에 승인한 답변의 구절은 다시 검토하게 하지 않는다. 번호는 승인한 항목과 겹치지 않는다.
        assertEquals(listOf(2 to "밥은 묵었나"), generated.draftItems.map { it.id to it.quote })
        assertEquals(CloneStatus.ACTIVE, generated.status)
        assertEquals(listOf("수건은 따로"), service.findUsableProfile(FindUsableProfileReqDto(CHILD, 1L)).map { it.quote })

        service.approve(ApproveProfileReqDto(PARENT, 1L, listOf(2)))

        assertEquals(
            listOf(1 to "수건은 따로", 2 to "밥은 묵었나"),
            service.findUsableProfile(FindUsableProfileReqDto(CHILD, 1L)).map { it.id to it.quote },
        )
        assertEquals(emptyList(), clone.draftProfile)
        assertFalse(answers.any { it.pending })
        // 자녀는 이미 대화할 수 있으므로 다시 알리지 않는다.
        verifyNoInteractions(notificationService)
    }

    @Test
    fun `꺼 둔 클론에 항목을 더해 승인해도 꺼진 채로 남는다`() {
        activeClone()
        setEnabled(false)
        draft = profileDraft("밥은 묵었나")

        answer("밥은 묵었나")
        service.generateProfile(CloneTargetReqDto(PARENT, 1L))
        service.approve(ApproveProfileReqDto(PARENT, 1L, listOf(2)))

        assertNull(service.findUsableClone(FindUsableProfileReqDto(CHILD, 1L)))
    }

    @Test
    fun `같은 답을 다시 저장하면 검토할 답변으로 보지 않고, 더한 답이 없으면 초안을 만들지 않는다`() {
        activeClone()
        service.answer(AnswerInterviewReqDto(PARENT, 1L, 1, "수건은 따로 빨아"))

        assertFalse(answers.any { it.pending })
        val ex = assertFailsWith<ExpectedException> { service.generateProfile(CloneTargetReqDto(PARENT, 1L)) }
        assertEquals(HttpStatus.BAD_REQUEST, ex.status)
        assertEquals(0, aiCalls)
    }

    @Test
    fun `동의를 철회한 부모의 답변은 저장하거나 AI에 보내지 않는다`() {
        activeClone()
        answer("밥은 묵었나")
        agreed -= PARENT

        listOf<() -> Unit>({ answer("새 답") }, { service.generateProfile(CloneTargetReqDto(PARENT, 1L)) }).forEach {
            assertEquals(HttpStatus.FORBIDDEN, assertFailsWith<ExpectedException> { it() }.status)
        }
        assertEquals("밥은 묵었나", answers.last().answer)
        assertEquals(0, aiCalls)
    }

    @Test
    fun `초안을 만드는 동안 답변이 바뀌면 옛 초안을 저장하지 않는다`() {
        val clone = activeClone()
        draft = profileDraft("밥은 묵었나")
        answer("밥은 묵었나")
        duringAiCall = {
            answers.removeLast()
            answers += answer(8, "밥 챙겨 먹어라").apply { pending = true }
        }

        val ex = assertFailsWith<ExpectedException> { service.generateProfile(CloneTargetReqDto(PARENT, 1L)) }

        assertEquals(HttpStatus.CONFLICT, ex.status)
        assertEquals(emptyList(), clone.draftProfile)
    }

    @Test
    fun `한 분류의 항목이 AI가 받는 개수를 넘으면 승인하지 않는다`() {
        val clone = activeClone()
        answers += answer(8, "밥은 묵었나").apply { pending = true }
        clone.draftProfile = (2..22).map { item(it, "밥은 묵었나", 8, ProfileCategory.EXPRESSION) }

        val ex = assertFailsWith<ExpectedException> { service.approve(ApproveProfileReqDto(PARENT, 1L, (2..22).toList())) }

        assertEquals(HttpStatus.BAD_REQUEST, ex.status)
        assertEquals(1, clone.approvedProfile.size)
        assertEquals(21, clone.draftProfile.size)
    }

    private fun setEnabled(enabled: Boolean) = service.setEnabled(SetCloneEnabledReqDto(PARENT, 1L, enabled))

    private fun answer(text: String) = service.answer(AnswerInterviewReqDto(PARENT, 1L, 8, text))

    private fun activeClone(): ParentClone {
        answers += answer(1, "수건은 따로 빨아")
        return ParentClone(
            childId = CHILD,
            parentId = PARENT,
            parentLabel = ParentLabel.MOM,
            status = CloneStatus.ACTIVE,
            approvedProfile = listOf(item(1, "수건은 따로", 1)),
            id = 1L,
        ).also(clones::add)
    }

    private fun answer(
        no: Int,
        text: String,
    ) = CloneInterviewAnswer(cloneId = 1L, questionNo = no, question = "질문", answer = text)

    private fun item(
        id: Int,
        quote: String,
        questionNo: Int,
        category: ProfileCategory = ProfileCategory.LIFESTYLE,
    ) = CloneProfileItem(id, category, "요약", quote, questionNo)

    private fun profileDraft(vararg quotes: String) =
        ProfileDraft(lifestyleTips = quotes.map { ProfileItem("요약", listOf(it)) }, advice = emptyList(), expressionTraits = emptyList())
}
