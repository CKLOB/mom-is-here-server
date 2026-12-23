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

    val theme = invitePageTheme(status, relation)
    val base = properties.normalizedBaseUrl()?.let(HtmlUtils::htmlEscape)
    val brandHtml =
        if (base != null) {
            """<a class="logo" href="$base/"><img src="$base/logo-white.png" alt="엄마왔다"></a>"""
        } else {
            """<p class="logo-text">엄마왔다</p>"""
        }
    val momHtml = base?.let { """<img class="mom" src="$it/mascot.png" alt="">""" } ?: ""
    val footerHtml =
        base?.let {
            """<footer><a href="$it/">엄마왔다 소개</a><span>·</span><a href="$it/support">고객 지원</a></footer>"""
        } ?: ""

    return """
        <!DOCTYPE html>
        <html lang="${language.code}">
        <head>
          <meta charset="UTF-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0">
          <meta name="robots" content="noindex, nofollow">
          <title>엄마왔다 초대</title>
          ${buildPreviewMetaHtml(status, relation, properties)}
          <link rel="stylesheet" href="https://cdn.jsdelivr.net/gh/orioncactus/pretendard@v1.3.9/dist/web/variable/pretendardvariable.min.css">
          <style>
            * { box-sizing: border-box; }
            body {
              margin: 0;
              min-height: 100vh;
              display: flex;
              flex-direction: column;
              align-items: center;
              padding: 40px 20px 32px;
              font-family: "Pretendard Variable", Pretendard, -apple-system, BlinkMacSystemFont, "Apple SD Gothic Neo", sans-serif;
              letter-spacing: -0.01em;
              word-break: keep-all;
              -webkit-font-smoothing: antialiased;
              background: linear-gradient(165deg, #2f7ff5 0%, #4b93f8 50%, #8bbcfc 100%) fixed;
              color: #191f28;
            }
            a { color: inherit; text-decoration: none; }
            .logo img { display: block; width: 168px; filter: drop-shadow(0 0 8px rgba(255, 255, 255, 0.35)); }
            .logo-text { margin: 0; color: #fff; font-size: 28px; font-weight: 800; }
            .stage { position: relative; width: 100%; max-width: 420px; margin-top: 28px; padding-top: 92px; }
            .mom { position: absolute; top: 0; left: 50%; z-index: 1; width: 150px; transform: translateX(-50%); animation: hop 3s cubic-bezier(0.16, 1, 0.3, 1) 0.6s infinite; }
            @keyframes hop { 0%, 60%, 100% { transform: translateX(-50%); } 70% { transform: translateX(-50%) translateY(-10px) rotate(-3deg); } 80% { transform: translateX(-50%); } }
            main {
              position: relative;
              z-index: 2;
              padding: 36px 24px 26px;
              border-radius: 28px;
              background: #fff;
              box-shadow: 0 24px 48px rgba(10, 50, 120, 0.25);
              text-align: center;
            }
            .badge { display: inline-block; margin: 0 0 14px; padding: 6px 12px; border-radius: 999px; background: ${theme.soft}; color: ${theme.accent}; font-size: 14px; font-weight: 700; }
            h1 { margin: 0 0 10px; font-size: 26px; line-height: 1.35; letter-spacing: -0.04em; }
            p.desc { margin: 0 0 24px; color: #4e5968; font-size: 16px; line-height: 1.6; }
            .code-box {
              position: relative;
              margin-bottom: 20px;
              padding: 18px 16px;
              border: 2px dashed ${theme.accent}55;
              border-radius: 18px;
              background: ${theme.soft};
            }
            .code-label { display: block; margin-bottom: 4px; color: #8b95a1; font-size: 13px; font-weight: 600; }
            .code-value { color: #191f28; font-size: 28px; font-weight: 800; letter-spacing: 4px; }
            .btn {
              display: block;
              width: 100%;
              margin-top: 10px;
              padding: 16px;
              border-radius: 14px;
              font-size: 16px;
              font-weight: 700;
              transition: background 0.2s;
            }
            .btn.primary { background: #3182f6; color: #fff; }
            .btn.primary:hover { background: #1b64da; }
            .btn.secondary { background: #f2f4f6; color: #333d4b; }
            .btn.secondary:hover { background: #e5e8eb; }
            .note { margin: 16px 0 0; color: #8b95a1; font-size: 13px; line-height: 1.6; }
            footer { display: flex; gap: 8px; margin-top: auto; padding-top: 32px; color: rgba(255, 255, 255, 0.85); font-size: 13px; font-weight: 500; }
            footer a:hover { color: #fff; }
            @media (prefers-reduced-motion: reduce) { .mom { animation: none; } }
          </style>
        </head>
        <body>
          $brandHtml
          <div class="stage">
            $momHtml
            <main>
              <span class="badge">${theme.label}</span>
              <h1>$heading</h1>
              <p class="desc">$description</p>
              $bodyHtml
            </main>
          </div>
          $footerHtml
        </body>
        </html>
        """.trimIndent()
}

/** 초대 안내 페이지의 상태 꼬리표 문구와 색. 관계별 색은 미리보기 이미지와 맞춘다. */
private data class InvitePageTheme(
    val label: String,
    val accent: String,
    val soft: String,
)

private fun invitePageTheme(
    status: InvitePageStatus,
    relation: RelationType?,
): InvitePageTheme =
    when (status) {
        InvitePageStatus.VALID ->
            when (relation) {
                RelationType.PARENT -> InvitePageTheme("부모님 초대", "#e8496b", "#ffeef2")
                RelationType.SIBLING -> InvitePageTheme("형제자매 초대", "#12a26b", "#e6f7ef")
                RelationType.FRIEND -> InvitePageTheme("친구 초대", "#f07a12", "#fff3e6")
                RelationType.OTHER, null -> InvitePageTheme("가족 초대", "#3182f6", "#e8f3ff")
            }
        InvitePageStatus.ACCEPTED -> InvitePageTheme("연결 완료", "#12a26b", "#e6f7ef")
        InvitePageStatus.EXPIRED -> InvitePageTheme("기간 만료", "#6b7684", "#f2f4f6")
        InvitePageStatus.REJECTED -> InvitePageTheme("처리된 초대", "#6b7684", "#f2f4f6")
        InvitePageStatus.NOT_FOUND -> InvitePageTheme("링크 확인 필요", "#6b7684", "#f2f4f6")
    }

private fun invitePreviewDescription(relation: RelationType?): String =
    when (relation) {
        RelationType.PARENT -> "부모님으로 함께해 달라는 초대예요. 링크를 눌러 엄마왔다에서 연결해 주세요."
        RelationType.SIBLING -> "형제자매로 함께해 달라는 초대예요. 링크를 눌러 엄마왔다에서 연결해 주세요."
        RelationType.FRIEND -> "친구로 함께해 달라는 초대예요. 링크를 눌러 엄마왔다에서 연결해 주세요."
        RelationType.OTHER, null -> "가족으로 함께해 달라는 초대예요. 링크를 눌러 엄마왔다에서 연결해 주세요."
    }

/** 미리보기 이미지: 웹(public/)에 있는 파일 경로와 크기. */
private data class PreviewImage(
    val path: String,
    val width: Int,
    val height: Int,
)

private val SERVICE_BANNER = PreviewImage("/og.jpg", 1200, 676)

/** 유효한 초대는 관계별 초대장 이미지를, 그 밖에는 서비스 배너를 쓴다. */
private fun previewImage(
    status: InvitePageStatus,
    relation: RelationType?,
): PreviewImage {
    if (status != InvitePageStatus.VALID) return SERVICE_BANNER
    val name =
        when (relation) {
            RelationType.PARENT -> "parent"
            RelationType.SIBLING -> "sibling"
            RelationType.FRIEND -> "friend"
            RelationType.OTHER, null -> "family"
        }
    return PreviewImage("/og-invite-$name.jpg", 1200, 630)
}

/**
 * 메신저 링크 미리보기(카카오톡·iMessage 등)용 Open Graph 태그.
 * 유효한 초대는 "초대장이 도착했어요" 문구와 관계별 초대장 이미지를, 쓸 수 없는 초대는 상태 안내와 서비스 배너를 보여 준다.
 * 이미지는 웹 도메인(app-link.base-url)에서 가져오고, 도메인이 없으면 이미지 태그를 뺀다.
 */
private fun buildPreviewMetaHtml(
    status: InvitePageStatus,
    relation: RelationType?,
    properties: InviteLinkProperties,
): String {
    val (title, description) =
        when (status) {
            InvitePageStatus.VALID -> "엄마왔다 초대장이 도착했어요" to invitePreviewDescription(relation)
            InvitePageStatus.EXPIRED -> "만료된 엄마왔다 초대예요" to "초대한 분에게 새 초대 링크를 요청해 주세요."
            InvitePageStatus.ACCEPTED -> "이미 수락된 엄마왔다 초대예요" to "엄마왔다 앱에서 연결을 확인해 주세요."
            InvitePageStatus.REJECTED -> "이미 처리된 엄마왔다 초대예요" to "필요하면 새 초대 링크를 요청해 주세요."
            InvitePageStatus.NOT_FOUND -> "유효하지 않은 엄마왔다 초대예요" to "링크가 올바른지 확인해 주세요."
        }
    val tags =
        mutableListOf(
            """<meta property="og:type" content="website">""",
            """<meta property="og:site_name" content="엄마왔다">""",
            """<meta property="og:title" content="${HtmlUtils.htmlEscape(title)}">""",
            """<meta property="og:description" content="${HtmlUtils.htmlEscape(description)}">""",
            """<meta name="description" content="${HtmlUtils.htmlEscape(description)}">""",
        )
    properties.normalizedBaseUrl()?.let { base ->
        val image = previewImage(status, relation)
        tags += """<meta property="og:image" content="${HtmlUtils.htmlEscape(base + image.path)}">"""
        tags += """<meta property="og:image:width" content="${image.width}">"""
        tags += """<meta property="og:image:height" content="${image.height}">"""
        tags += """<meta name="twitter:card" content="summary_large_image">"""
    }
    return tags.joinToString("\n          ")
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
