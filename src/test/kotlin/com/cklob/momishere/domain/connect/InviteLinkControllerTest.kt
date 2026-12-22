package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberLanguage
import org.hamcrest.Matchers.containsString
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import kotlin.test.Test

class InviteLinkControllerTest {
    private val connectService = mock(ConnectService::class.java)

    private fun mockMvc(properties: InviteLinkProperties): MockMvc =
        MockMvcBuilders.standaloneSetup(InviteLinkController(properties, connectService)).build()

    @Test
    fun `iOS 설정이 없으면 AASA는 404다`() {
        mockMvc(InviteLinkProperties())
            .perform(get("/.well-known/apple-app-site-association"))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `iOS 설정이 있으면 AASA를 application json으로 응답한다`() {
        val props =
            InviteLinkProperties(
                ios = IosAppLinkProperties(teamId = "TEAM123", bundleId = "com.cklob.momishere"),
            )

        mockMvc(props)
            .perform(get("/.well-known/apple-app-site-association"))
            .andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.applinks.details[0].appIDs[0]").value("TEAM123.com.cklob.momishere"))
            .andExpect(jsonPath("$.applinks.details[0].components[0]['/']").value("/invite/*"))
    }

    @Test
    fun `Android 설정이 없으면 assetlinks는 404다`() {
        mockMvc(InviteLinkProperties())
            .perform(get("/.well-known/assetlinks.json"))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `Android 설정이 있으면 assetlinks를 application json으로 응답한다`() {
        val props =
            InviteLinkProperties(
                android =
                    AndroidAppLinkProperties(
                        packageName = "com.cklob.momishere",
                        sha256CertFingerprints = listOf("AA:BB:CC"),
                    ),
            )

        mockMvc(props)
            .perform(get("/.well-known/assetlinks.json"))
            .andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$[0].relation[0]").value("delegate_permission/common.handle_all_urls"))
            .andExpect(jsonPath("$[0].target.package_name").value("com.cklob.momishere"))
            .andExpect(jsonPath("$[0].target.sha256_cert_fingerprints[0]").value("AA:BB:CC"))
    }

    @Test
    fun `유효한 초대 코드는 200 HTML 안내 페이지를 돌려준다`() {
        given(connectService.getInvitePageStatus("ABCD2345")).willReturn(InvitePageStatus.VALID)

        mockMvc(InviteLinkProperties())
            .perform(get("/invite/ABCD2345"))
            .andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
            .andExpect(content().string(containsString("ABCD2345")))
            .andExpect(content().string(containsString("ummawatda://invite/ABCD2345")))
    }

    @Test
    fun `부모 초대 안내 페이지는 앱 열기 링크에 관계를 넘긴다`() {
        given(connectService.getInvitePageStatus("PARENT01")).willReturn(InvitePageStatus.VALID)
        given(connectService.getInviteRelation("PARENT01")).willReturn(RelationType.PARENT)

        mockMvc(InviteLinkProperties())
            .perform(get("/invite/PARENT01"))
            .andExpect(status().isOk)
            .andExpect(content().string(containsString("ummawatda://invite/PARENT01?type=parent")))
    }

    @Test
    fun `없는 초대 코드는 404 HTML 안내 페이지를 돌려준다`() {
        given(connectService.getInvitePageStatus("MISSING1")).willReturn(InvitePageStatus.NOT_FOUND)

        mockMvc(InviteLinkProperties())
            .perform(get("/invite/MISSING1"))
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
            .andExpect(content().string(containsString("유효하지 않은 초대 링크예요")))
    }

    @Test
    fun `만료되거나 이미 수락된 초대 코드는 410 HTML 안내 페이지를 돌려준다`() {
        given(connectService.getInvitePageStatus("EXPIRED1")).willReturn(InvitePageStatus.EXPIRED)
        given(connectService.getInvitePageStatus("ACCEPT01")).willReturn(InvitePageStatus.ACCEPTED)

        val mvc = mockMvc(InviteLinkProperties())

        mvc
            .perform(get("/invite/EXPIRED1"))
            .andExpect(status().isGone)
            .andExpect(content().string(containsString("만료된 초대 링크예요")))

        mvc
            .perform(get("/invite/ACCEPT01"))
            .andExpect(status().isGone)
            .andExpect(content().string(containsString("이미 수락된 초대 링크예요")))
    }

    @Test
    fun `초대한 회원의 언어에 따라 html lang 속성을 설정한다`() {
        given(connectService.getInvitePageStatus("ENINVITE")).willReturn(InvitePageStatus.VALID)
        given(connectService.getInviteLanguage("ENINVITE")).willReturn(MemberLanguage.EN)

        mockMvc(InviteLinkProperties())
            .perform(get("/invite/ENINVITE"))
            .andExpect(status().isOk)
            .andExpect(content().string(containsString("""<html lang="en">""")))
    }
}
