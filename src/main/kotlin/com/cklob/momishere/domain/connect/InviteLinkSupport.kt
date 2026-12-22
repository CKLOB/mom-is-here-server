package com.cklob.momishere.domain.connect

import com.cklob.momishere.domain.auth.MemberLanguage
import org.springframework.web.util.HtmlUtils
import org.springframework.web.util.UriUtils
import java.nio.charset.StandardCharsets
import java.time.Instant

private const val DEFAULT_APP_SCHEME = "ummawatda"
private val VALID_SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*$")

enum class InvitePageStatus {
    VALID,
    EXPIRED,
    ACCEPTED,
    REJECTED,
    NOT_FOUND,
}

fun resolveInvitePageStatus(
    invite: ConnectionInvite?,
    now: Instant = Instant.now(),
): InvitePageStatus =
    when {
        invite == null -> InvitePageStatus.NOT_FOUND
        invite.status == InviteStatus.ACCEPTED -> InvitePageStatus.ACCEPTED
        invite.status == InviteStatus.REJECTED -> InvitePageStatus.REJECTED
        !invite.expiresAt.isAfter(now) -> InvitePageStatus.EXPIRED
        else -> InvitePageStatus.VALID
    }

fun buildAppleAppSiteAssociation(properties: InviteLinkProperties): Map<String, Any>? {
    val appId = properties.ios.appId ?: return null
    return mapOf(
        "applinks" to
            mapOf(
                "details" to
                    listOf(
                        mapOf(
                            "appIDs" to listOf(appId),
                            "components" to
                                listOf(
                                    mapOf(
                                        "/" to "/invite/*",
                                        "comment" to "초대 링크",
                                    ),
                                ),
                        ),
                    ),
            ),
    )
}

fun buildAndroidAssetLinks(properties: InviteLinkProperties): List<Map<String, Any>>? {
    val packageName = properties.android.normalizedPackageName ?: return null
    val fingerprints = properties.android.normalizedFingerprints
    if (fingerprints.isEmpty()) return null
    return listOf(
        mapOf(
            "relation" to listOf("delegate_permission/common.handle_all_urls"),
            "target" to
                mapOf(
                    "namespace" to "android_app",
                    "package_name" to packageName,
                    "sha256_cert_fingerprints" to fingerprints,
                ),
        ),
    )
}

/** 앱 초대 화면이 읽는 관계 값. 앱 링크의 ?type= 값과 맞춘다. */
fun inviteAppType(relation: RelationType): String =
    when (relation) {
        RelationType.PARENT -> "parent"
        RelationType.SIBLING -> "sibling"
        RelationType.FRIEND, RelationType.OTHER -> "friend"
    }

private fun inviteHeading(relation: RelationType?): String =
    when (relation) {
        RelationType.PARENT -> "부모님으로 초대받으셨어요"
        RelationType.SIBLING -> "형제자매로 초대받으셨어요"
        RelationType.FRIEND -> "친구로 초대받으셨어요"
        RelationType.OTHER, null -> "가족 초대를 받으셨어요"
    }

fun renderInviteLandingHtml(
    code: String,
    status: InvitePageStatus,
    properties: InviteLinkProperties,
    relation: RelationType? = null,
    language: MemberLanguage = MemberLanguage.KO,
): String {
    val scheme = sanitizeAppScheme(properties.appScheme)
    val escapedCode = HtmlUtils.htmlEscape(code)
    val encodedCode = UriUtils.encodePathSegment(code, StandardCharsets.UTF_8)
    val iosStoreUrl = sanitizeHttpUrl(properties.ios.storeUrl)
    val androidStoreUrl = sanitizeHttpUrl(properties.android.storeUrl)

    val (heading, description, bodyHtml) =
        when (status) {
            InvitePageStatus.VALID -> {
                val typeQuery = relation?.let { "?type=${inviteAppType(it)}" } ?: ""
                val appLinkHref = HtmlUtils.htmlEscape("$scheme://invite/$encodedCode$typeQuery")
                val storeButtons = buildStoreButtonsHtml(iosStoreUrl, androidStoreUrl)
                Triple(
                    inviteHeading(relation),
                    "엄마왔다 앱에서 초대를 수락하면 바로 연결할 수 있어요.",
                    """
                    <div class="code-box">
                      <span class="code-label">초대 코드</span>
                      <strong class="code-value">$escapedCode</strong>
                    </div>
                    <a class="btn primary" href="$appLinkHref">엄마왔다 앱에서 열기</a>
                    $storeButtons
                    """.trimIndent(),
                )
            }

            InvitePageStatus.EXPIRED ->
                Triple(
                    "만료된 초대 링크예요",
                    "초대 유효 기간이 지났습니다. 초대한 분에게 새 초대 링크를 요청해 주세요.",
                    "",
                )

            InvitePageStatus.ACCEPTED -> {
                val appHomeHref = HtmlUtils.htmlEscape("$scheme://")
                Triple(
                    "이미 수락된 초대 링크예요",
                    "이미 연결이 완료된 초대입니다. 엄마왔다 앱에서 확인해 주세요.",
                    """<a class="btn primary" href="$appHomeHref">엄마왔다 앱 열기</a>""",
                )
            }

            InvitePageStatus.REJECTED ->
                Triple(
                    "이미 처리된 초대 링크예요",
                    "더 이상 사용할 수 없는 초대입니다. 필요하면 새 초대 링크를 요청해 주세요.",
                    "",
                )

            InvitePageStatus.NOT_FOUND ->
                Triple(
                    "유효하지 않은 초대 링크예요",
                    "초대 코드를 찾을 수 없습니다. 링크가 올바른지 확인해 주세요.",
                    "",
                )
        }

    return """
        <!DOCTYPE html>
        <html lang="${language.code}">
        <head>
          <meta charset="UTF-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0">
          <meta name="robots" content="noindex, nofollow">
          <title>엄마왔다 초대</title>
          <style>
            * { box-sizing: border-box; }
            body {
              margin: 0;
              min-height: 100vh;
              display: flex;
              align-items: center;
              justify-content: center;
              padding: 24px;
              font-family: -apple-system, BlinkMacSystemFont, "Apple SD Gothic Neo", "Pretendard", sans-serif;
              background: #faf7f2;
              color: #222;
            }
            main {
              width: 100%;
              max-width: 400px;
              background: #fff;
              border-radius: 20px;
              padding: 32px 24px;
              box-shadow: 0 8px 24px rgba(0, 0, 0, 0.06);
              text-align: center;
            }
            .brand { font-size: 14px; font-weight: 600; color: #8c6a4a; margin: 0 0 8px; }
            h1 { font-size: 22px; margin: 0 0 12px; line-height: 1.35; }
            p.desc { font-size: 15px; color: #555; margin: 0 0 24px; line-height: 1.5; }
            .code-box {
              background: #f5f1eb;
              border-radius: 12px;
              padding: 14px 16px;
              margin-bottom: 20px;
            }
            .code-label { display: block; font-size: 12px; color: #777; margin-bottom: 4px; }
            .code-value { font-size: 20px; letter-spacing: 2px; font-family: ui-monospace, monospace; }
            .btn {
              display: block;
              width: 100%;
              padding: 14px 16px;
              border-radius: 12px;
              text-decoration: none;
              font-weight: 600;
              font-size: 15px;
              margin-top: 10px;
            }
            .btn.primary { background: #222; color: #fff; }
            .btn.secondary { background: #f1ede7; color: #222; }
            .note { font-size: 13px; color: #777; margin-top: 18px; line-height: 1.5; }
          </style>
        </head>
        <body>
          <main>
            <p class="brand">엄마왔다</p>
            <h1>$heading</h1>
            <p class="desc">$description</p>
            $bodyHtml
          </main>
        </body>
        </html>
        """.trimIndent()
}

private fun buildStoreButtonsHtml(
    iosStoreUrl: String?,
    androidStoreUrl: String?,
): String {
    val buttons = mutableListOf<String>()
    if (iosStoreUrl != null) {
        buttons += """<a class="btn secondary" href="${HtmlUtils.htmlEscape(iosStoreUrl)}">App Store에서 다운로드</a>"""
    }
    if (androidStoreUrl != null) {
        buttons += """<a class="btn secondary" href="${HtmlUtils.htmlEscape(androidStoreUrl)}">Google Play에서 다운로드</a>"""
    }
    return if (buttons.isNotEmpty()) {
        buttons.joinToString("\n")
    } else {
        """<p class="note">앱이 아직 설치되어 있지 않다면 스토어에서 '엄마왔다'를 검색해 설치해 주세요.</p>"""
    }
}

private fun sanitizeAppScheme(raw: String): String {
    val trimmed = raw.trim()
    return if (VALID_SCHEME_REGEX.matches(trimmed)) trimmed else DEFAULT_APP_SCHEME
}

private fun sanitizeHttpUrl(raw: String): String? {
    val trimmed = raw.trim()
    return if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) trimmed else null
}
