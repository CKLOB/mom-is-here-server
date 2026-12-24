package com.cklob.momishere.domain.ai.websearch

import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val ME = 1L
private val DAY_24 = LocalDate.of(2026, 12, 24)
private val DAY_25 = LocalDate.of(2026, 12, 25)

class WebSearchServiceTest {
    private val repository = mock(AiWebSearchRepository::class.java)

    private fun service(
        enabled: Boolean = true,
        dailyLimit: Int = 20,
        now: String = "2026-12-24T03:00:00Z",
    ) = WebSearchService(repository, WebSearchProperties(enabled, dailyLimit), Clock.fixed(Instant.parse(now), ZoneOffset.UTC))

    @Test
    fun `환경변수가 꺼져 있으면 횟수를 건드리지 않고 찾지 않는다`() {
        assertNull(service(enabled = false).reserve(ME))

        verifyNoInteractions(repository)
    }

    @Test
    fun `설정과 한도가 맞아 횟수를 세었으면 센 날짜를 주고 세지 못했으면 null이다`() {
        given(repository.reserve(ME, DAY_24, 1, 20)).willReturn(1, 0)

        assertEquals(DAY_24, service().reserve(ME))
        assertNull(service().reserve(ME))
    }

    @Test
    fun `한도는 한국 시각 자정에 새로 센다`() {
        given(repository.reserve(ME, DAY_24, 1, 20)).willReturn(1)
        given(repository.reserve(ME, DAY_25, 1, 20)).willReturn(1)

        assertEquals(DAY_24, service(now = "2026-12-24T14:59:59Z").reserve(ME))
        assertEquals(DAY_25, service(now = "2026-12-24T15:00:00Z").reserve(ME))
    }

    @Test
    fun `한 번에 셀 횟수가 하루 한도보다 많으면 찾지 않는다`() {
        assertNull(service(dailyLimit = 2).reserve(ME, 3))
        assertNull(service(dailyLimit = 0).reserve(ME))

        verifyNoInteractions(repository)
    }

    @Test
    fun `설정은 기본이 켜짐이고 본인이 끈 값을 준다`() {
        given(repository.findById(ME)).willReturn(Optional.empty())
        given(repository.findById(2L)).willReturn(Optional.of(AiWebSearch(memberId = 2L, enabled = false)))

        assertEquals(WebSearchSettingResDto(enabled = true, available = true), service().get(ME))
        assertEquals(WebSearchSettingResDto(enabled = false, available = true), service().get(2L))
        assertEquals(WebSearchSettingResDto(enabled = true, available = false), service(enabled = false).get(ME))
    }

    @Test
    fun `서버가 켜기 전에도 본인 설정을 미리 끌 수 있다`() {
        assertEquals(WebSearchSettingResDto(enabled = false, available = false), service(enabled = false).update(ME, false))

        verify(repository).saveEnabled(ME, false)
    }
}
