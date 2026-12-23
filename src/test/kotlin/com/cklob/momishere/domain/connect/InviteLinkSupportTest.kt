package com.cklob.momishere.domain.connect

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InviteLinkSupportTest {
    @Test
    fun `도메인이 비어 있으면 shareUrl은 null이다`() {
        val props = InviteLinkProperties(baseUrl = "  ")

        assertNull(props.buildInviteUrl("ABCD2345"))
    }

    @Test
    fun `도메인의 끝 슬래시와 스킴을 정리해 초대 링크를 만든다`() {
        assertEquals(
            "https://ummawatda.com/invite/ABCD2345",
            InviteLinkProperties(baseUrl = "https://ummawatda.com/").buildInviteUrl("ABCD2345"),
        )
        assertEquals(
            "https://ummawatda.com/invite/ABCD2345",
            InviteLinkProperties(baseUrl = "ummawatda.com").buildInviteUrl("ABCD2345"),
        )
    }

    @Test
    fun `iOS 팀 ID나 번들 ID가 비어 있으면 AASA는 null이다`() {
        assertNull(buildAppleAppSiteAssociation(InviteLinkProperties()))
        assertNull(buildAppleAppSiteAssociation(InviteLinkProperties(ios = IosAppLinkProperties(teamId = "TEAM123"))))
        assertNull(buildAppleAppSiteAssociation(InviteLinkProperties(ios = IosAppLinkProperties(bundleId = "com.cklob.momishere"))))
    }

    @Test
    fun `iOS 팀 ID와 번들 ID가 있으면 invite 경로용 AASA를 만든다`() {
        val props =
            InviteLinkProperties(
                ios = IosAppLinkProperties(teamId = "TEAM12345", bundleId = "com.cklob.momishere"),
            )

        val aasa = assertNotNull(buildAppleAppSiteAssociation(props))

        @Suppress("UNCHECKED_CAST")
        val applinks = aasa["applinks"] as Map<String, Any>

        @Suppress("UNCHECKED_CAST")
        val details = applinks["details"] as List<Map<String, Any>>
        assertEquals(listOf("TEAM12345.com.cklob.momishere"), details.single()["appIDs"])

        @Suppress("UNCHECKED_CAST")
        val components = details.single()["components"] as List<Map<String, Any>>
        assertEquals("/invite/*", components.single()["/"])
    }

    @Test
    fun `Android 패키지명이나 SHA-256 지문이 없으면 assetlinks는 null이다`() {
        assertNull(buildAndroidAssetLinks(InviteLinkProperties()))
        assertNull(
            buildAndroidAssetLinks(
                InviteLinkProperties(android = AndroidAppLinkProperties(packageName = "com.cklob.momishere")),
            ),
        )
        assertNull(
            buildAndroidAssetLinks(
                InviteLinkProperties(
                    android =
                        AndroidAppLinkProperties(
                            packageName = "com.cklob.momishere",
                            sha256CertFingerprints = listOf(" ", ""),
                        ),
                ),
            ),
        )
    }

    @Test
    fun `Android 패키지명과 지문이 있으면 공백을 정리해 assetlinks를 만든다`() {
        val props =
            InviteLinkProperties(
                android =
                    AndroidAppLinkProperties(
                        packageName = "com.cklob.momishere",
                        sha256CertFingerprints = listOf(" AA:BB ", "", "CC:DD"),
                    ),
            )

        val links = assertNotNull(buildAndroidAssetLinks(props))
        val entry = links.single()
        assertEquals(listOf("delegate_permission/common.handle_all_urls"), entry["relation"])

        @Suppress("UNCHECKED_CAST")
        val target = entry["target"] as Map<String, Any>
        assertEquals("android_app", target["namespace"])
        assertEquals("com.cklob.momishere", target["package_name"])
        assertEquals(listOf("AA:BB", "CC:DD"), target["sha256_cert_fingerprints"])
    }

    @Test
    fun `초대 상태에 따라 안내 페이지 상태를 구분한다`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")

        assertEquals(InvitePageStatus.NOT_FOUND, resolveInvitePageStatus(null, now))
        assertEquals(
            InvitePageStatus.VALID,
            resolveInvitePageStatus(invite(InviteStatus.PENDING, now.plusSeconds(60)), now),
        )
        assertEquals(
            InvitePageStatus.EXPIRED,
            resolveInvitePageStatus(invite(InviteStatus.PENDING, now.minusSeconds(1)), now),
        )
        assertEquals(
            InvitePageStatus.ACCEPTED,
            resolveInvitePageStatus(invite(InviteStatus.ACCEPTED, now.plusSeconds(60)), now),
        )
        assertEquals(
            InvitePageStatus.REJECTED,
            resolveInvitePageStatus(invite(InviteStatus.REJECTED, now.plusSeconds(60)), now),
        )
    }

    @Test
    fun `유효한 초대 HTML은 코드·앱 열기 링크·스토어 버튼을 포함한다`() {
        val props =
            InviteLinkProperties(
                appScheme = "ummawatda",
                ios = IosAppLinkProperties(storeUrl = "https://apps.apple.com/app/id12345"),
                android = AndroidAppLinkProperties(storeUrl = "https://play.google.com/store/apps/details?id=com.cklob.momishere"),
            )

        val html = renderInviteLandingHtml("ABCD2345", InvitePageStatus.VALID, props)

        assertTrue(html.contains("ABCD2345"))
        assertTrue(html.contains("href=\"ummawatda://invite/ABCD2345\""))
        assertTrue(html.contains("https://apps.apple.com/app/id12345"))
        assertTrue(html.contains("https://play.google.com/store/apps/details?id=com.cklob.momishere"))
    }

    @Test
    fun `초대 관계가 있으면 앱 열기 링크에 type을 붙이고 제목에 관계를 보여준다`() {
        val parent = renderInviteLandingHtml("ABCD2345", InvitePageStatus.VALID, InviteLinkProperties(), RelationType.PARENT)
        val sibling = renderInviteLandingHtml("ABCD2345", InvitePageStatus.VALID, InviteLinkProperties(), RelationType.SIBLING)
        val other = renderInviteLandingHtml("ABCD2345", InvitePageStatus.VALID, InviteLinkProperties(), RelationType.OTHER)

        assertTrue(parent.contains("href=\"ummawatda://invite/ABCD2345?type=parent\""))
        assertTrue(parent.contains("부모님으로 초대받으셨어요"))
        assertTrue(sibling.contains("href=\"ummawatda://invite/ABCD2345?type=sibling\""))
        assertTrue(other.contains("href=\"ummawatda://invite/ABCD2345?type=friend\""))
        assertTrue(other.contains("가족 초대를 받으셨어요"))
    }

    @Test
    fun `스토어 URL이 없거나 안전하지 않은 스킴이면 스토어 버튼 대신 안내 문구를 보여준다`() {
        val props =
            InviteLinkProperties(
                ios = IosAppLinkProperties(storeUrl = "javascript:alert(1)"),
                android = AndroidAppLinkProperties(storeUrl = ""),
            )

        val html = renderInviteLandingHtml("ABCD2345", InvitePageStatus.VALID, props)

        assertFalse(html.contains("javascript:"))
        assertTrue(html.contains("스토어에서 '엄마왔다'를 검색해 설치해 주세요"))
    }

    @Test
    fun `유효한 초대는 링크 미리보기에 초대장 문구와 웹 배너를 넣는다`() {
        val html =
            renderInviteLandingHtml(
                "ABCD2345",
                InvitePageStatus.VALID,
                InviteLinkProperties(baseUrl = "https://ummawatda.com/"),
                RelationType.PARENT,
            )

        assertTrue(html.contains("<meta property=\"og:title\" content=\"엄마왔다 초대장이 도착했어요\">"))
        assertTrue(html.contains("부모님으로 함께해 달라는 초대예요"))
        assertTrue(html.contains("<meta property=\"og:image\" content=\"https://ummawatda.com/og-invite-parent.jpg\">"))
    }

    @Test
    fun `초대 관계마다 다른 초대장 이미지를 쓰고 쓸 수 없는 초대는 서비스 배너를 쓴다`() {
        val props = InviteLinkProperties(baseUrl = "https://ummawatda.com")

        fun image(
            status: InvitePageStatus,
            relation: RelationType?,
        ) = Regex("og:image\" content=\"([^\"]+)\"").find(renderInviteLandingHtml("ABCD2345", status, props, relation))!!.groupValues[1]

        assertEquals("https://ummawatda.com/og-invite-sibling.jpg", image(InvitePageStatus.VALID, RelationType.SIBLING))
        assertEquals("https://ummawatda.com/og-invite-friend.jpg", image(InvitePageStatus.VALID, RelationType.FRIEND))
        assertEquals("https://ummawatda.com/og-invite-family.jpg", image(InvitePageStatus.VALID, RelationType.OTHER))
        assertEquals("https://ummawatda.com/og.jpg", image(InvitePageStatus.EXPIRED, null))
    }

    @Test
    fun `만료된 초대는 미리보기에 만료 안내를 넣고 도메인이 없으면 이미지를 뺀다`() {
        val html = renderInviteLandingHtml("ABCD2345", InvitePageStatus.EXPIRED, InviteLinkProperties())

        assertTrue(html.contains("<meta property=\"og:title\" content=\"만료된 엄마왔다 초대예요\">"))
        assertFalse(html.contains("og:image"))
    }

    @Test
    fun `초대 코드의 특수 문자는 HTML 이스케이프와 URL 인코딩한다`() {
        val html = renderInviteLandingHtml("<script>\"x\"</script>", InvitePageStatus.VALID, InviteLinkProperties())

        assertFalse(html.contains("<script>"))
        assertTrue(html.contains("&lt;script&gt;&quot;x&quot;&lt;/script&gt;"))
    }

    private fun invite(
        status: InviteStatus,
        expiresAt: Instant,
    ) = ConnectionInvite(
        inviterId = 1L,
        code = "ABCD2345",
        relationType = RelationType.PARENT,
        expiresAt = expiresAt,
        status = status,
    )
}
