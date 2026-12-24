package com.cklob.momishere.domain.ai.chat

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.clone.CloneProfileItem
import com.cklob.momishere.domain.ai.clone.ParentLabel
import com.cklob.momishere.domain.ai.clone.ProfileCategory
import com.cklob.momishere.domain.connect.ConnectionResDto
import com.cklob.momishere.domain.connect.RelationType
import com.cklob.momishere.global.ai.client.infrastructure.Serializer
import com.cklob.momishere.global.ai.client.models.ChatRequest
import com.cklob.momishere.global.ai.client.models.ChatTurn
import com.cklob.momishere.global.ai.client.models.CustomPersona
import com.cklob.momishere.global.ai.client.models.ParentProfile
import com.cklob.momishere.global.exception.ExpectedException
import org.springframework.http.HttpStatus
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatSupportTest {
    private val mapper = Serializer.jacksonObjectMapper

    private fun read(stream: String) =
        readChatStream(
            stream.trimIndent().byteInputStream().bufferedReader(),
            mapper,
            { ExpectedException("problem ${it.code}", HttpStatus.SERVICE_UNAVAILABLE) },
            ::invalidChatResponse,
        )

    private fun message(
        role: ChatRole,
        content: String,
    ) = AiMessage(conversationId = 1, role = role, content = content)

    private fun profileItem(
        id: Int,
        quote: String,
        category: ProfileCategory = ProfileCategory.ADVICE,
    ) = CloneProfileItem(id = id, category = category, summary = "요약$id", quote = quote, questionNo = 1)

    private fun connection(
        id: Long,
        counterpart: Long,
        parent: Long? = counterpart,
    ) = ConnectionResDto(id, counterpart, RelationType.PARENT, canShareDaily = false, parentMemberId = parent)

    @Test
    fun `delta를 이어 붙인 답변과 done의 출처와 작업 후보와 부모 질문 제안을 읽는다`() {
        val result =
            read(
                """
                event: delta
                data: {"text":"뒤집어서 "}

                event: delta
                data: {"text":"빠세요."}

                event: done
                data: {"sources":[{"origin":"common","id":"c1","title":"세탁","category":"세탁","sourceName":"기관","sourceUrl":"https://a.kr"},{"origin":"family","id":"f1","kind":"tip","title":"우리 집 팁"},{"origin":"parentProfile","id":"2","label":"엄마","text":"요약"}],"taskCandidates":[{"title":"수건 삶기","dueHint":"오늘 저녁"}],"askParent":{"question":"김치 국물은요?","reason":"가족 지식에 없어요"}}

                """,
            )

        assertEquals("뒤집어서 빠세요.", result.answer)
        assertEquals(
            listOf(
                ChatSource(title = "세탁", name = "기관", url = "https://a.kr"),
                ChatSource(title = "우리 집 팁", name = "가족 팁", url = "", origin = SourceOrigin.FAMILY),
            ),
            toChatSources(result.done),
        )
        assertEquals(
            "수건 삶기",
            result.done.taskCandidates
                .single()
                .title,
        )
        assertEquals(
            "오늘 저녁",
            result.done.taskCandidates
                .single()
                .dueHint,
        )
        assertEquals("김치 국물은요?", result.done.askParent?.question)
    }

    @Test
    fun `error 이벤트는 AI 서비스 오류 규칙으로 바꿔 던진다`() {
        val e =
            assertFailsWith<ExpectedException> {
                read(
                    """
                    event: delta
                    data: {"text":"뒤"}

                    event: error
                    data: {"title":"t","status":503,"detail":"d","code":"UPSTREAM_ERROR","retryable":true,"requestId":null}

                    """,
                )
            }

        assertEquals("problem UPSTREAM_ERROR", e.message)
    }

    @Test
    fun `done 없이 끝나거나 답변이 비어 있으면 502다`() {
        val noDone = assertFailsWith<ExpectedException> { read("event: delta\ndata: {\"text\":\"뒤\"}\n\n") }
        val noAnswer = assertFailsWith<ExpectedException> { read("event: done\ndata: {\"sources\":[],\"taskCandidates\":[]}\n\n") }

        assertEquals(HttpStatus.BAD_GATEWAY, noDone.status)
        assertEquals(HttpStatus.BAD_GATEWAY, noAnswer.status)
    }

    @Test
    fun `done 뒤의 이벤트는 읽지 않는다`() {
        val result =
            read(
                "event: delta\ndata: {\"text\":\"답\"}\n\nevent: done\ndata: {\"sources\":[],\"taskCandidates\":[]}\n\nevent: delta\ndata: {\"text\":\"늦은\"}\n\n",
            )

        assertEquals("답", result.answer)
    }

    @Test
    fun `대화 이력은 오래된 순으로 바꾸고 맨 앞의 AI 답변은 빼고 4000자로 자른다`() {
        val newestFirst =
            listOf(
                message(ChatRole.ASSISTANT, "b".repeat(5000)),
                message(ChatRole.USER, "두번째"),
                message(ChatRole.ASSISTANT, "답1"),
                message(ChatRole.USER, "첫번째"),
                message(ChatRole.ASSISTANT, "맨 앞 답변"),
            )

        val turns = toChatTurns(newestFirst)

        assertEquals(listOf("첫번째", "답1", "두번째"), turns.dropLast(1).map { it.content })
        assertEquals(ChatTurn.Role.USER, turns.first().role)
        assertEquals(4000, turns.last().content.length)
    }

    @Test
    fun `요청에 스타일과 부모 프로필과 가족 ID를 담는다`() {
        val parent =
            ChatParent(
                memberId = 7,
                label = ParentLabel.DAD,
                profile = listOf(profileItem(1, "밥 챙겨", ProfileCategory.ADVICE), profileItem(2, "아이고", ProfileCategory.EXPRESSION)),
            )

        val request = buildChatRequest("질문", emptyList(), AiStyle.METICULOUS, parent)

        assertEquals(ChatRequest.Style.THOROUGH, request.style)
        assertEquals("7", request.familyId)
        assertEquals(ParentProfile.Label.아빠, request.parentProfile?.label)
        assertEquals(listOf("1"), request.parentProfile?.advice?.map { it.id })
        assertEquals(
            listOf("밥 챙겨"),
            request.parentProfile
                ?.advice
                ?.single()
                ?.quotes,
        )
        assertEquals(listOf("2"), request.parentProfile?.expressionTraits?.map { it.id })
        assertEquals(emptyList(), request.parentProfile?.lifestyleTips)
    }

    @Test
    fun `프로필 없는 부모는 가족 ID만 보내고 부모가 없으면 둘 다 보내지 않는다`() {
        val withoutProfile = buildChatRequest("질문", emptyList(), AiStyle.GENTLE, ChatParent(7, emptyList()))
        val noParent = buildChatRequest("질문", emptyList(), AiStyle.GENTLE, null)

        assertNull(withoutProfile.parentProfile)
        assertEquals("7", withoutProfile.familyId)
        assertNull(noParent.parentProfile)
        assertNull(noParent.familyId)
    }

    @Test
    fun `사용자 지정 페르소나가 있으면 ChatRequest에 customPersona가 camelCase로 직렬화된다`() {
        val persona = CustomPersona(name = "우리 엄마", relationLabel = "엄마", traits = "따뜻하고 다정하다")
        val request = buildChatRequest("질문", emptyList(), AiStyle.GENTLE, null, persona)

        assertEquals(persona, request.customPersona)
        val json = mapper.readTree(mapper.writeValueAsString(request))
        assertEquals("우리 엄마", json.path("customPersona").path("name").asText())
        assertEquals("엄마", json.path("customPersona").path("relationLabel").asText())
        assertEquals("따뜻하고 다정하다", json.path("customPersona").path("traits").asText())
    }

    @Test
    fun `쓸 수 있는 클론이 있으면 그 부모를 고르고 없으면 가장 먼저 연결된 부모를 고른다`() {
        val connections =
            listOf(
                connection(id = 9, counterpart = 20),
                connection(id = 3, counterpart = 10),
                connection(id = 5, counterpart = 30, parent = null),
            )
        val clone = ChatParent(20, listOf(profileItem(1, "가")))

        assertEquals(clone, pickChatParent(clone, connections))
        assertEquals(ChatParent(10, emptyList()), pickChatParent(null, connections))
        assertNull(pickChatParent(null, emptyList()))
    }

    @Test
    fun `AI 답변이 쓴 부모 프로필 항목만 부모 원문 출처로 돌려주고 모르는 id는 버린다`() {
        val family = listOf(profileItem(1, "가"), profileItem(2, "나"))
        val sources =
            parseChatDone(
                """
                {"sources":[
                  {"origin":"parentProfile","id":"2","label":"엄마","text":"요약"},
                  {"origin":"parentProfile","id":"99","label":"엄마","text":"요약"},
                  {"origin":"family","id":"1","kind":"tip","title":"팁"}
                ],"taskCandidates":[]}
                """.trimIndent(),
                mapper,
            )

        assertEquals(listOf(FamilySource(ProfileCategory.ADVICE, "나")), citedFamilySources(family, sources))
    }

    @Test
    fun `웹 출처는 열 수 있는 http 주소만 세 개까지 읽고 찾았는지를 안다`() {
        fun web(vararg sources: String) = parseChatDone("""{"sources":[${sources.joinToString(",")}],"searched":true}""", mapper)

        val done =
            web(
                """{"title":"남산서울타워\n운영 시간","url":"https://tower.example.com/hours?lang=ko"}""",
                """{"origin":"web","title":" ","url":"http://news.example.com/1"}""",
                """{"title":"스크립트","url":"javascript:alert(1)"}""",
                """{"title":"앱 링크","url":"intent://pay#Intent;end"}""",
                """{"title":"속인 주소","url":"https://bank.example.com@evil.example.com/"}""",
                """{"title":"주소 아님","url":"https://"}""",
                """{"title":"너무 긴 주소","url":"https://example.com/${"a".repeat(2000)}"}""",
                """{"title":"주소 없음"}""",
                """{"title":"같은 주소","url":"http://news.example.com/1"}""",
                """{"origin":"family","id":"3","kind":"tip","title":"가족 팁"}""",
                """{"title":"${"가".repeat(300)}","url":"HTTPS://example.com/3"}""",
                """{"title":"넷째","url":"https://example.com/4"}""",
            )

        assertEquals(
            listOf(
                ChatSource("남산서울타워 운영 시간", "", "https://tower.example.com/hours?lang=ko", origin = SourceOrigin.WEB),
                ChatSource("news.example.com", "", "http://news.example.com/1", origin = SourceOrigin.WEB),
                ChatSource("가".repeat(200), "", "HTTPS://example.com/3", origin = SourceOrigin.WEB),
            ),
            done.web,
        )
        assertEquals(1, done.family.size)
        assertTrue(done.searched)
        assertTrue(web().searched)
        assertFalse(parseChatDone("""{"sources":[]}""", mapper).searched)
        assertTrue(parseChatDone("""{"sources":[{"title":"a","url":"https://example.com"}]}""", mapper).searched)
    }

    @Test
    fun `지금 쓸 수 있는 클론을 근거로 한 메시지만 가족 출처를 보여 준다`() {
        val sources = listOf(FamilySource(ProfileCategory.ADVICE, "밥은 꼭 챙겨 먹어"))

        assertEquals(sources, visibleFamilySources(cloneId = 3, familySources = sources, usableCloneIds = setOf(3)))
        assertEquals(emptyList(), visibleFamilySources(cloneId = 3, familySources = sources, usableCloneIds = emptySet()))
        assertEquals(emptyList(), visibleFamilySources(cloneId = null, familySources = sources, usableCloneIds = setOf(3)))
    }

    @Test
    fun `지금 쓸 수 있는 클론 ID만 노출하고 철회된 클론은 null로 내린다`() {
        assertEquals(3L, visibleCloneId(cloneId = 3L, usableCloneIds = setOf(3L)))
        assertNull(visibleCloneId(cloneId = 3L, usableCloneIds = emptySet()))
        assertNull(visibleCloneId(cloneId = null, usableCloneIds = setOf(3L)))
    }

    @Test
    fun `대화 제목과 미리보기는 공백과 줄바꿈을 한 칸으로 정리하고 길이를 제한한다`() {
        assertEquals("흰옷에 묻은 김치 국물 빼는 법", buildConversationTitle("  흰옷에\n묻은\t김치   국물 빼는 법  "))
        assertEquals(50, buildConversationTitle("가".repeat(80)).length)
        assertEquals(100, buildMessagePreview("나".repeat(150)).length)
    }

    @Test
    fun `대화 목록 커서를 인코딩하고 다시 디코딩한다`() {
        val lastMessageAt = Instant.parse("2026-12-18T01:23:45.123456Z")
        val encoded = encodeConversationCursor(lastMessageAt, 42L)
        val decoded = decodeConversationCursor(encoded)

        assertEquals(ConversationCursor(lastMessageAt, 42L), decoded)
        assertNull(decodeConversationCursor(null))
        assertNull(decodeConversationCursor("   "))
    }

    @Test
    fun `형식이 잘못된 대화 목록 커서는 400 오류를 던진다`() {
        val badBase64 = assertFailsWith<ExpectedException> { decodeConversationCursor("%%%") }
        val badFormat = assertFailsWith<ExpectedException> { decodeConversationCursor("YWJj") }

        assertEquals(HttpStatus.BAD_REQUEST, badBase64.status)
        assertEquals(HttpStatus.BAD_REQUEST, badFormat.status)
    }
}
