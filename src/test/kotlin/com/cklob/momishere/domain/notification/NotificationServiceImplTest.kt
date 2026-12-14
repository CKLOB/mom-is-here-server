package com.cklob.momishere.domain.notification

import com.cklob.momishere.domain.ai.AiStyle
import com.cklob.momishere.domain.ai.AiStyleResDto
import com.cklob.momishere.domain.ai.AiStyleService
import com.cklob.momishere.domain.ai.GetAiStyleReqDto
import com.cklob.momishere.global.ai.AiServiceClient
import com.cklob.momishere.global.ai.AiServiceProperties
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.web.client.RestClient
import kotlin.test.Test

class NotificationServiceImplTest {
    private val settingRepository = mock(NotificationSettingRepository::class.java)
    private val deviceTokenRepository = mock(DeviceTokenRepository::class.java)
    private val sentRepository = mock(SentNotificationRepository::class.java)
    private val pushSender = mock(PushSender::class.java)
    private val styleService = mock(AiStyleService::class.java)

    // AI_BASE_URL이 비어 있어 모든 호출이 503으로 실패한다.
    private val service =
        NotificationServiceImpl(
            settingRepository,
            deviceTokenRepository,
            sentRepository,
            pushSender,
            styleService,
            AiServiceClient(RestClient.builder(), AiServiceProperties()),
        )

    @Test
    fun `AI 서비스가 실패해도 템플릿 문구로 잔소리를 보낸다`() {
        given(settingRepository.findByMemberId(1L)).willReturn(NotificationSetting(memberId = 1L))
        given(styleService.get(GetAiStyleReqDto(1L))).willReturn(AiStyleResDto(AiStyle.GENTLE, "부드러운 안내"))
        given(
            deviceTokenRepository.findAllByMemberId(1L),
        ).willReturn(listOf(DeviceToken(memberId = 1L, token = "t", platform = Platform.IOS)))

        service.sendNagging(1L, "빨래", 2)

        verify(pushSender).send("t", Platform.IOS, "엄빠", buildNaggingMessage("빨래", NotificationIntensity.MEDIUM))
    }

    @Test
    fun `강도를 AI 서비스 숫자로 바꾼다`() {
        kotlin.test.assertEquals(
            listOf(1, 2, 3),
            NotificationIntensity.entries.map { it.toNagIntensity().value },
        )
    }
}
