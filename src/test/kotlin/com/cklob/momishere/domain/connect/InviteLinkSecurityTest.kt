package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberRepository
import com.cklob.momishere.global.security.JwtProvider
import com.cklob.momishere.global.security.SecurityConfig
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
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
    fun `well-known과 초대 안내 경로는 인증 없이 접근할 수 있다`() {
        given(connectService.getInvitePageStatus("ABCD2345")).willReturn(InvitePageStatus.VALID)

        mockMvc
            .perform(get("/.well-known/apple-app-site-association"))
            .andExpect(status().isNotFound)

        mockMvc
            .perform(get("/.well-known/assetlinks.json"))
            .andExpect(status().isNotFound)

        mockMvc
            .perform(get("/invite/ABCD2345"))
            .andExpect(status().isOk)
    }

    @Test
    fun `보호된 API는 인증 없이 접근하면 401이다`() {
        mockMvc
            .perform(get("/v1/connections"))
            .andExpect(status().isUnauthorized)
    }
}
