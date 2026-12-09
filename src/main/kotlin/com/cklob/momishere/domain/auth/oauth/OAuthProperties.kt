package com.cklob.momishere.domain.auth.oauth

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

enum class OAuthProvider {
    GOOGLE,
    KAKAO,
    APPLE,
}

/**
 * 공급자별 ID 토큰 검증 설정. clientIds가 비어 있는 공급자로는 로그인할 수 없다(503).
 * clientIds는 ID 토큰의 aud로 받아들일 값이다. 다른 앱에 발급된 토큰을 막는다.
 */
@ConfigurationProperties("oauth")
data class OAuthProperties(
    val google: GoogleProperties = GoogleProperties(),
    val kakao: KakaoProperties = KakaoProperties(),
    val apple: AppleProperties = AppleProperties(),
    /** 다시 로그인해 본인 확인할 때 ID 토큰이 발급된 지 이 시간 안이어야 한다. */
    val reauthMaxAge: Duration = Duration.ofMinutes(5),
    val timeout: Duration = Duration.ofSeconds(10),
)

data class GoogleProperties(
    /** iOS·Android·웹 OAuth 클라이언트 ID */
    val clientIds: List<String> = emptyList(),
    val jwkSetUri: String = "https://www.googleapis.com/oauth2/v3/certs",
)

data class KakaoProperties(
    /** 네이티브 앱 키 (카카오 SDK로 받은 ID 토큰의 aud) */
    val clientIds: List<String> = emptyList(),
    /** 탈퇴할 때 연결 끊기에 쓰는 어드민 키. 비어 있으면 연결 끊기를 건너뛴다. */
    val adminKey: String = "",
    val jwkSetUri: String = "https://kauth.kakao.com/.well-known/jwks.json",
    val apiBaseUrl: String = "https://kapi.kakao.com",
)

data class AppleProperties(
    /** 첫 값이 앱 번들 ID다. authorization code 교환과 토큰 철회의 client_id로 쓴다. */
    val clientIds: List<String> = emptyList(),
    val teamId: String = "",
    /** Sign in with Apple 키(.p8)의 Key ID */
    val keyId: String = "",
    /** .p8 파일 내용(PEM). 줄바꿈은 \n으로 넣어도 된다. 비어 있으면 탈퇴 시 Apple 철회를 건너뛴다. */
    val privateKey: String = "",
    /** refresh token을 암호화하는 AES-256 키(32바이트)의 base64. 비어 있으면 refresh token을 저장하지 않는다. */
    val refreshTokenKey: String = "",
    val jwkSetUri: String = "https://appleid.apple.com/auth/keys",
    val baseUrl: String = "https://appleid.apple.com",
) {
    val signInKeyConfigured: Boolean
        get() = clientIds.isNotEmpty() && teamId.isNotBlank() && keyId.isNotBlank() && privateKey.isNotBlank()
}
