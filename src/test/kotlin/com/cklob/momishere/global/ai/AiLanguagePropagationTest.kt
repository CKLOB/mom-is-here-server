package com.cklob.momishere.global.ai

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleResDto
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.domain.auth.MemberLanguage
import com.cklob.momishere.domain.auth.MemberService
import com.cklob.momishere.domain.briefing.BriefingItem
import com.cklob.momishere.domain.briefing.BriefingItemRepository
import com.cklob.momishere.domain.briefing.BriefingServiceImpl
import com.cklob.momishere.domain.briefing.BriefingSummary
import com.cklob.momishere.domain.briefing.BriefingSummaryRepository
import com.cklob.momishere.domain.calendar.CalendarService
import com.cklob.momishere.domain.calendar.TodayResDto
import com.cklob.momishere.domain.calendar.WeatherForecast
import com.cklob.momishere.domain.fridge.AiIngredientVisionAnalyzer
import com.cklob.momishere.domain.fridge.FridgeScanIngredientRepository
import com.cklob.momishere.domain.fridge.FridgeScanRepository
import com.cklob.momishere.domain.fridge.FridgeServiceImpl
import com.cklob.momishere.domain.knowhow.family.FamilyRecipeService
import com.cklob.momishere.domain.knowhow.family.FindApprovedFamilyRecipesReqDto
import com.cklob.momishere.domain.knowhow.guide.CreateGuideReqDto
import com.cklob.momishere.domain.knowhow.guide.GuideServiceImpl
import com.cklob.momishere.domain.knowhow.guide.LifeGuide
import com.cklob.momishere.domain.knowhow.guide.LifeGuideItem
import com.cklob.momishere.domain.knowhow.guide.LifeGuideItemRepository
import com.cklob.momishere.domain.knowhow.guide.LifeGuideRepository
import com.cklob.momishere.domain.knowhow.guide.LifeGuideSourceRepository
import com.cklob.momishere.domain.routine.RoutineService
import com.cklob.momishere.global.InMemoryTransactionManager
import com.cklob.momishere.global.ai.client.models.IngredientCandidate
import com.sun.net.httpserver.HttpServer
import org.mockito.BDDMockito.given
import org.mockito.Mockito.any
import org.mockito.Mockito.anyList
import org.mockito.Mockito.mock
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AiLanguagePropagationTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val aiServiceClient =
        AiServiceClient(
            RestClient.builder(),
            AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "svc-token"),
        )
    private var capturedBody: String? = null

    @AfterTest
    fun stop() = server.stop(0)

    private fun stubEndpoint(
        path: String,
        responseBody: String,
        contentType: String = "application/json",
    ) {
        server.createContext(path) { exchange ->
            capturedBody = exchange.requestBody.readAllBytes().decodeToString()
            val bytes = responseBody.toByteArray()
            exchange.responseHeaders.add("Content-Type", contentType)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    @Test
    fun `냉장고 사진 인식 요청에 language form field를 포함한다`() {
        stubEndpoint("/v1/fridge", """{"ingredients":[{"name":"egg","quantity":2,"unit":"ea","uncertain":true}]}""")
        val analyzer = AiIngredientVisionAnalyzer(aiServiceClient)

        val candidates = analyzer.analyze(1L, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()), MemberLanguage.EN)

        assertEquals(listOf(IngredientCandidate("egg", BigDecimal(2), "ea", uncertain = true)), candidates)
        assertTrue(capturedBody!!.contains("name=\"image\""))
        assertTrue(capturedBody!!.contains("name=\"language\""))
        assertTrue(capturedBody!!.contains("en"))
    }

    @Test
    fun `냉장고 레시피 추천 요청 JSON에 회원 language를 소문자로 포함한다`() {
        stubEndpoint("/v1/recipes", """{"dishes":[]}""")
        val memberService = mock(MemberService::class.java)
        val familyRecipeService = mock(FamilyRecipeService::class.java)
        given(memberService.findLanguage(1L)).willReturn(MemberLanguage.JA)
        given(
            familyRecipeService.findApprovedFor(FindApprovedFamilyRecipesReqDto(1L, listOf("卵"), 20)),
        ).willReturn(emptyList())

        val service =
            FridgeServiceImpl(
                fridgeScanRepository = mock(FridgeScanRepository::class.java),
                fridgeScanIngredientRepository = mock(FridgeScanIngredientRepository::class.java),
                visionAnalyzer = AiIngredientVisionAnalyzer(aiServiceClient),
                familyRecipeService = familyRecipeService,
                memberService = memberService,
                aiServiceClient = aiServiceClient,
                transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            )

        service.recommend(1L, listOf("卵"))

        assertTrue(capturedBody!!.contains("\"language\":\"ja\""))
    }

    @Test
    fun `생활 가이드 생성 요청 JSON에 회원 language를 소문자로 포함한다`() {
        val sse =
            "event: done\n" +
                "data: {\"supplies\":[\"detergent\"],\"steps\":[\"wash\"],\"checklist\":[],\"sources\":[],\"taskCandidates\":[]}\n\n"
        stubEndpoint("/v1/guides", sse, "text/event-stream; charset=utf-8")
        val memberService = mock(MemberService::class.java)
        val aiStyleService = mock(AiStyleService::class.java)
        val guideRepo = mock(LifeGuideRepository::class.java)
        val itemRepo = mock(LifeGuideItemRepository::class.java)
        val sourceRepo = mock(LifeGuideSourceRepository::class.java)
        given(memberService.findLanguage(1L)).willReturn(MemberLanguage.EN)
        given(aiStyleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(guideRepo.save(any(LifeGuide::class.java))).willAnswer { invocation ->
            val g = invocation.getArgument<LifeGuide>(0)
            LifeGuide(memberId = g.memberId, title = g.title, routineTaskId = g.routineTaskId, id = 10L)
        }
        given(itemRepo.saveAll(anyList<LifeGuideItem>())).willAnswer { invocation ->
            invocation.getArgument<List<LifeGuideItem>>(0).mapIndexed { index, item ->
                LifeGuideItem(
                    guideId = item.guideId,
                    kind = item.kind,
                    position = item.position,
                    content = item.content,
                    checked = item.checked,
                    id = (index + 1).toLong(),
                )
            }
        }
        given(sourceRepo.saveAll(anyList())).willAnswer { it.getArgument(0) }

        val tx =
            object : TransactionTemplate() {
                override fun <T> execute(action: TransactionCallback<T>): T? = action.doInTransaction(mock(TransactionStatus::class.java))
            }
        val service =
            GuideServiceImpl(
                lifeGuideRepository = guideRepo,
                lifeGuideItemRepository = itemRepo,
                lifeGuideSourceRepository = sourceRepo,
                routineService = mock(RoutineService::class.java),
                aiStyleService = aiStyleService,
                memberService = memberService,
                aiServiceClient = aiServiceClient,
                transactionTemplate = tx,
            )

        service.createGuide(1L, CreateGuideReqDto(question = "How to do laundry?"))

        assertTrue(capturedBody!!.contains("\"language\":\"en\""))
    }

    @Test
    fun `브리핑 요청 JSON에 회원 language를 소문자로 포함하고 AI가 비면 언어별 날씨 제목으로 대체한다`() {
        stubEndpoint("/v1/briefings", """{"items":[]}""")
        val briefingRepo = mock(BriefingItemRepository::class.java)
        val routineService = mock(RoutineService::class.java)
        val calendarService = mock(CalendarService::class.java)
        val aiStyleService = mock(AiStyleService::class.java)
        val memberService = mock(MemberService::class.java)

        given(briefingRepo.findAllByMemberIdAndBriefingDate(1L, LocalDate.now())).willReturn(emptyList())
        given(routineService.listRoutines(1L)).willReturn(emptyList())
        given(calendarService.getToday(1L)).willReturn(
            TodayResDto(
                calendarIntegrated = false,
                events = emptyList(),
                weather = WeatherForecast(regionCode = "11", summary = "Clear", temperatureCelsius = 21.0),
            ),
        )
        given(memberService.findLanguage(1L)).willReturn(MemberLanguage.EN)
        given(aiStyleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(briefingRepo.saveAll(anyList<BriefingItem>())).willAnswer { invocation ->
            invocation.getArgument<List<BriefingItem>>(0).mapIndexed { index, item ->
                BriefingItem(
                    memberId = item.memberId,
                    briefingDate = item.briefingDate,
                    sourceType = item.sourceType,
                    sourceId = item.sourceId,
                    title = item.title,
                    reason = item.reason,
                    priority = item.priority,
                    id = (index + 1).toLong(),
                )
            }
        }

        val service =
            BriefingServiceImpl(
                briefingItemRepository = briefingRepo,
                briefingSummaryRepository = mock(BriefingSummaryRepository::class.java) { it.arguments.firstOrNull() as? BriefingSummary },
                routineService = routineService,
                calendarService = calendarService,
                aiStyleService = aiStyleService,
                memberService = memberService,
                aiServiceClient = aiServiceClient,
                transactionTemplate = TransactionTemplate(InMemoryTransactionManager()),
            )

        val result = service.getTodayBriefing(1L)

        assertTrue(capturedBody!!.contains("\"language\":\"en\""))
        assertEquals(1, result.size)
        assertEquals("Today's Weather", result[0].title)
        assertEquals("Today's weather: Clear, 21.0°C", result[0].reason)
    }
}
