package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.ai.chat.ChatService
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.notification.NotificationService
import org.mockito.BDDMockito.given
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.mock
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ParentQuestionServiceImplTest {
    private val parentQuestionRepository = mock(ParentQuestionRepository::class.java)
    private val connectService = mock(ConnectService::class.java)
    private val chatService = mock(ChatService::class.java)
    private val familyRecipeService = mock(FamilyRecipeService::class.java)
    private val notificationService = mock(NotificationService::class.java)
    private val memberService =
        mock(MemberService::class.java).apply {
            given(findLanguage(anyLong())).willReturn(MemberLanguage.KO)
        }
    private val service =
        ParentQuestionServiceImpl(
            parentQuestionRepository = parentQuestionRepository,
            connectService = connectService,
            chatService = chatService,
            familyRecipeService = familyRecipeService,
            notificationService = notificationService,
            memberService = memberService,
        )

    @Test
    fun `받은 질문 목록에서 연결된 자녀는 표시 이름을 내려주고 연결이 끊긴 자녀는 null이다`() {
        given(connectService.listConnections(2L))
            .willReturn(
                listOf(
                    ConnectionResDto(
                        id = 1L,
                        counterpartMemberId = 1L,
                        relationType = RelationType.PARENT,
                        canShareDaily = false,
                        parentMemberId = 2L,
                        displayName = "민지",
                    ),
                ),
            )
        given(parentQuestionRepository.findAllByParentMemberIdOrderByIdDesc(2L))
            .willReturn(
                listOf(
                    ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "된장찌개 간 맞추는 법?", aiAnswer = null, id = 10L),
                    ParentQuestion(askerMemberId = 9L, parentMemberId = 2L, question = "예전 질문", aiAnswer = null, id = 11L),
                ),
            )

        val questions = service.listReceived(2L)

        assertEquals(2, questions.size)
        assertEquals("민지", questions[0].displayName)
        assertNull(questions[1].displayName)
    }

    @Test
    fun `보낸 질문 목록에서 연결된 부모는 표시 이름을 내려주고 연결이 끊긴 부모는 null이다`() {
        given(connectService.listConnections(1L))
            .willReturn(
                listOf(
                    ConnectionResDto(
                        id = 1L,
                        counterpartMemberId = 2L,
                        relationType = RelationType.PARENT,
                        canShareDaily = true,
                        parentMemberId = 2L,
                        displayName = "김영희",
                    ),
                ),
            )
        given(parentQuestionRepository.findAllByAskerMemberIdOrderByIdDesc(1L))
            .willReturn(
                listOf(
                    ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "세탁기 코스?", aiAnswer = null, id = 10L),
                    ParentQuestion(askerMemberId = 1L, parentMemberId = 3L, question = "끊긴 부모 질문", aiAnswer = null, id = 11L),
                ),
            )

        val questions = service.listSent(1L)

        assertEquals(2, questions.size)
        assertEquals("김영희", questions[0].displayName)
        assertNull(questions[1].displayName)
    }

    @Test
    fun `질문 단건 조회 시 연결이 끊긴 상대의 표시 이름은 노출하지 않는다`() {
        given(parentQuestionRepository.findById(10L))
            .willReturn(Optional.of(ParentQuestion(askerMemberId = 1L, parentMemberId = 2L, question = "질문", aiAnswer = null, id = 10L)))
        given(connectService.listConnections(1L)).willReturn(emptyList())

        val question = service.get(1L, 10L)

        assertNull(question.displayName)
    }
}
