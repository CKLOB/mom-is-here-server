package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberRepository
import com.cklob.momishere.global.security.JwtProvider
import com.cklob.momishere.global.security.SecurityConfig
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import kotlin.test.Test

@WebMvcTest(InviteLinkController::class)
@Import(SecurityConfig::class)
@EnableConfigurationProperties(InviteLinkProperties::class)
class InviteLinkSecurityTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var connectService: ConnectService

    @MockitoBean
    private lateinit var jwtProvider: JwtProvider

    @MockitoBean
    private lateinit var memberRepository: MemberRepository

    @Test
    fun `초대 안내 경로는 인증 없이 상태에 따라 200·404·410을 반환한다`() {
        given(connectService.getInvitePageStatus("VALID001")).willReturn(InvitePageStatus.VALID)
        given(connectService.getInvitePageStatus("MISSING1")).willReturn(InvitePageStatus.NOT_FOUND)
        given(connectService.getInvitePageStatus("EXPIRED1")).willReturn(InvitePageStatus.EXPIRED)
        given(connectService.getInvitePageStatus("ACCEPT01")).willReturn(InvitePageStatus.ACCEPTED)
        given(connectService.getInvitePageStatus("REJECT01")).willReturn(InvitePageStatus.REJECTED)

        mockMvc
            .perform(get("/invite/VALID001"))
            .andExpect(status().isOk)

        mockMvc
            .perform(get("/invite/MISSING1"))
            .andExpect(status().isNotFound)

        mockMvc
            .perform(get("/invite/EXPIRED1"))
            .andExpect(status().isGone)

        mockMvc
            .perform(get("/invite/ACCEPT01"))
            .andExpect(status().isGone)

        mockMvc
            .perform(get("/invite/REJECT01"))
            .andExpect(status().isGone)
    }

    @Test
    fun `well-known 경로는 플랫폼 식별자가 비어 있으면 인증 없이 404를 반환한다`() {
        mockMvc
            .perform(get("/.well-known/apple-app-site-association"))
            .andExpect(status().isNotFound)

        mockMvc
            .perform(get("/.well-known/assetlinks.json"))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `보호된 API와 공개 목록 밖의 경로는 인증 없이 접근하면 401이다`() {
        mockMvc
            .perform(get("/v1/connections"))
            .andExpect(status().isUnauthorized)

        mockMvc
            .perform(get("/nonexistent-path"))
            .andExpect(status().isUnauthorized)
    }
}

@WebMvcTest(InviteLinkController::class)
@Import(SecurityConfig::class)
@EnableConfigurationProperties(InviteLinkProperties::class)
@TestPropertySource(
    properties = [
        "app-link.ios.team-id=TEAM123",
        "app-link.ios.bundle-id=com.cklob.momishere",
        "app-link.android.package-name=com.cklob.momishere",
        "app-link.android.sha256-cert-fingerprints=AA:BB:CC",
    ],
)
class InviteLinkConfiguredSecurityTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var connectService: ConnectService

    @MockitoBean
    private lateinit var jwtProvider: JwtProvider

    @MockitoBean
    private lateinit var memberRepository: MemberRepository

    @Test
    fun `well-known 경로는 플랫폼 식별자가 설정되면 인증 없이 200 JSON을 반환한다`() {
        mockMvc
            .perform(get("/.well-known/apple-app-site-association"))
            .andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))

        mockMvc
            .perform(get("/.well-known/assetlinks.json"))
            .andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
    }
}
