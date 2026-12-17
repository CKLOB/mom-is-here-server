package com.cklob.momishere.domain.connect

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 초대 유니버설 링크(iOS)·앱 링크(Android) 설정.
 * 도메인이나 플랫폼 식별자가 비어 있어도 서버는 정상 기동하며,
 * 도메인이 없으면 InviteResDto.shareUrl은 null, 플랫폼 값이 없으면 각 well-known 엔드포인트는 404다.
 */
@ConfigurationProperties("app-link")
data class InviteLinkProperties(
    /** 공유 링크 기준 주소 (예: https://ummawatda.com). 비어 있으면 shareUrl은 null이다. */
    val baseUrl: String = "",
    /** 앱 커스텀 스킴 (fallback HTML 페이지의 앱 열기 버튼에 사용). */
    val appScheme: String = "ummawatda",
    val ios: IosAppLinkProperties = IosAppLinkProperties(),
    val android: AndroidAppLinkProperties = AndroidAppLinkProperties(),
) {
    /** 끝 슬래시를 제거하고 스킴이 없으면 https://를 붙인 기준 주소. 비어 있으면 null이다. */
    fun normalizedBaseUrl(): String? {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        return if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun buildInviteUrl(code: String): String? = normalizedBaseUrl()?.let { "$it/invite/$code" }
}

data class IosAppLinkProperties(
    val teamId: String = "",
    val bundleId: String = "",
    val storeUrl: String = "",
) {
    val appId: String?
        get() {
            val team = teamId.trim()
            val bundle = bundleId.trim()
            return if (team.isNotBlank() && bundle.isNotBlank()) "$team.$bundle" else null
        }
}

data class AndroidAppLinkProperties(
    val packageName: String = "",
    val sha256CertFingerprints: List<String> = emptyList(),
    val storeUrl: String = "",
) {
    val normalizedPackageName: String?
        get() = packageName.trim().ifBlank { null }

    val normalizedFingerprints: List<String>
        get() = sha256CertFingerprints.map { it.trim() }.filter { it.isNotBlank() }

    val isConfigured: Boolean
        get() = normalizedPackageName != null && normalizedFingerprints.isNotEmpty()
}
