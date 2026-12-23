package com.cklob.momishere.domain.knowhow.family

import com.cklob.momishere.domain.consent.ConsentService
import com.cklob.momishere.domain.consent.ConsentType
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import com.sun.net.httpserver.HttpServer
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FamilyKnowledgeIndexWorkerTest {
    @Test
    fun `승인된 레시피는 JSON으로 색인에 올린다`() {
        var contentType = ""
        var body = ""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/knowledge/family/2/items/7") { exchange ->
            contentType = exchange.requestHeaders.getFirst("Content-Type")
            body = exchange.requestBody.readBytes().decodeToString()
            exchange.sendResponseHeaders(204, -1)
            exchange.close()
        }
        server.start()
        val tasks = mock(FamilyKnowledgeIndexTaskRepository::class.java)
        val recipes = mock(FamilyRecipeRepository::class.java)
        val consentService = mock(ConsentService::class.java)
        val task = FamilyKnowledgeIndexTask(familyId = 2L, recipeId = 7L)
        val recipe =
            FamilyRecipe(
                authorMemberId = 1L,
                kind = FamilyRecipeKind.RECIPE,
                title = "된장찌개",
                body = "",
                status = ApprovalStatus.APPROVED,
                reviewedByMemberId = 2L,
                indexFamilyId = 2L,
                id = 7L,
            )
        given(tasks.findAllByOrderByIdAsc()).willReturn(listOf(task))
        given(recipes.findById(7L)).willReturn(Optional.of(recipe))
        listOf(1L, 2L).forEach { given(consentService.isAgreed(it, ConsentType.FAMILY_CONNECT)).willReturn(true) }

        try {
            FamilyKnowledgeIndexWorker(
                taskRepository = tasks,
                familyRecipeRepository = recipes,
                ingredientRepository = mock(FamilyRecipeIngredientRepository::class.java),
                stepRepository = mock(FamilyRecipeStepRepository::class.java),
                aiServiceClient =
                    AiServiceClient(
                        RestClient.builder(),
                        AiServiceProperties(baseUrl = "http://127.0.0.1:${server.address.port}", serviceToken = "t"),
                    ),
                consentService = consentService,
            ).flush()
        } finally {
            server.stop(0)
        }

        assertEquals("application/json", contentType)
        assertTrue(body.startsWith("{") && body.contains("\"title\":\"된장찌개\""), body)
        verify(tasks).delete(task)
    }
}
