# OAuth 로그인 명세 (Google · 카카오 · Apple)

서버와 앱이 맞춰야 하는 동작과 API 계약이다. 결정 배경은 [ADR 0013](../adr/0013-oauth-only-login.md), 콘솔 등록·키·환경 변수 같은 준비 작업은 [setup/oauth-login.md](../setup/oauth-login.md).

## 1. 범위

- 로그인 수단은 Google, 카카오, Apple 세 가지뿐이다. 이메일·비밀번호, 휴대폰·이메일 인증번호 가입은 없다.
- Apple 로그인은 iOS 앱에서만 제공한다. Android는 카카오·Google만.
- 로그인과 가입은 같은 API다. 처음 보는 계정이면 서버가 회원을 만든다.

## 2. 로그인 흐름

```
앱                                   공급자 SDK                  서버
 │ 1. 원문 nonce 생성                    │                         │
 │ 2. 로그인(SHA-256(nonce) 전달) ──────▶│                         │
 │◀──────────── 3. ID 토큰 (+ Apple: authorizationCode, 첫 로그인 때 이름)
 │ 4. POST /v1/auth/oauth/login ─────────────────────────────────▶│
 │                                       │   5. 공개키로 토큰 검증 │
 │                                       │   6. 계정 조회·없으면 가입
 │◀──────────────────────── 7. accessToken, refreshToken, newMember, onboardingCompletedAt
 │ 8. newMember = true 또는 onboardingCompletedAt = null → 약관 동의 / 온보딩
 │    onboardingCompletedAt != null → 홈
```

- 앱은 토큰을 `expo-secure-store`에 보관한다.
- 약관 동의 결과 저장은 이 명세 범위 밖이다 (동의 API를 따른다).

## 3. API

모든 오류 응답 본문은 `{ "status": 401, "message": "..." }` 형식이다. `message`는 사용자에게 그대로 보여 줘도 되는 한국어 문장이다.

### 3-1. OAuth 로그인 · 가입

`POST /v1/auth/oauth/login` (인증 불필요)

요청

```json
{
  "provider": "KAKAO",
  "idToken": "eyJraWQiOi...",
  "nonce": "f1c9e0d2-...",
  "nickname": "민지",
  "authorizationCode": null
}
```

| 필드                | 필수 | 설명                                                                                                   |
| ------------------- | ---- | ------------------------------------------------------------------------------------------------------ |
| `provider`          | O    | `GOOGLE` · `KAKAO` · `APPLE`                                                                           |
| `idToken`           | O    | 공급자 SDK가 준 ID 토큰(OIDC). 카카오는 콘솔에서 OpenID Connect를 켜야 온다.                           |
| `nonce`             |      | 앱이 만든 **원문** nonce. 공급자에는 이 값의 SHA-256 hex를 넘긴다. 200자 이하.                        |
| `nickname`          |      | 처음 가입할 때 쓸 이름. 50자 이하. 이미 가입한 회원이면 무시한다.                                      |
| `authorizationCode` |      | Apple 로그인일 때만. Apple이 함께 준 값. 탈퇴 시 Apple 연결 철회에 쓴다. 1000자 이하.                 |

응답 `200`

```json
{
  "accessToken": "eyJhbGciOi...",
  "refreshToken": "q2Vx...",
  "newMember": true,
  "onboardingCompletedAt": null
}
```

| 필드                    | 설명                                                                  |
| ----------------------- | --------------------------------------------------------------------- |
| `accessToken`           | API 호출용. `Authorization: Bearer <accessToken>`. 30분               |
| `refreshToken`          | 재발급용. 14일. 재발급할 때마다 바뀐다.                               |
| `newMember`             | 이번 호출로 회원이 만들어졌으면 `true`                                |
| `onboardingCompletedAt` | 온보딩 완료 시각(ISO-8601). `null`이면 온보딩 미완료 상태             |

오류

| 상태 | 언제                                                                       | 앱 처리                       |
| ---- | -------------------------------------------------------------------------- | ----------------------------- |
| 400  | 필수 값 없음, 길이 초과, `provider` 값이 틀림                              | 앱 버그. 로그를 남긴다.       |
| 401  | 서명 불일치, 만료, 다른 앱에 발급된 토큰(`aud`), 발급자(`iss`) 불일치, nonce 불일치 | 공급자 로그인을 다시 한다.    |
| 503  | 그 공급자의 서버 설정이 없음, 공급자 공개키를 받아 오지 못함                | 잠시 후 다시 시도 안내.       |

### 3-2. 토큰 재발급 · 로그아웃 · 내 정보 · 온보딩 · 탈퇴

| API                                      | 설명                                                                                      |
| ---------------------------------------- | ----------------------------------------------------------------------------------------- |
| `POST /v1/auth/token/reissue`            | `{ refreshToken }` → `{ accessToken, refreshToken }`. 쓴 refreshToken은 무효가 된다. 실패 401 |
| `POST /v1/auth/logout`                   | 이 회원의 refreshToken을 모두 무효화. `204`                                               |
| `GET /v1/members/me`                     | 내 정보 조회 (`id`, `email`, `nickname`, `displayName`, `language`, `createdAt`, `onboardingCompletedAt`). `200` |
| `PATCH /v1/members/me`                   | 내 프로필 수정 (`{ displayName?, language? }`). 생략한 필드는 유지. `200`                           |
| `POST /v1/members/me/onboarding/complete`| 온보딩 완료 처리(멱등). 이미 완료됐으면 기존 `onboardingCompletedAt`을 유지해 반환. `200` |
| `DELETE /v1/members/me`                  | 회원과 데이터 삭제 후 공급자 연결을 끊는다 (5장). `204`                                   |

앱은 API가 401이면 재발급을 한 번 시도하고, 그것도 401이면 로그인 화면으로 보낸다. 로그아웃·탈퇴 뒤에는 공급자 SDK에서도 로그아웃한다.

### 3-3. 음성 등록 본인 확인 (변경)

`POST /v1/ai-voice/clones/me` (multipart)의 `password` 파라미터가 없어지고 아래 둘로 바뀐다.

| 파라미터         | 설명                                                    |
| ---------------- | ------------------------------------------------------- |
| `reauthProvider` | `GOOGLE` · `KAKAO` · `APPLE`. 이 회원이 가입한 공급자   |
| `reauthIdToken`  | 그 공급자로 **방금 다시 로그인**해 받은 ID 토큰         |

- 토큰이 이 회원의 계정이 아니거나, 발급된 지 5분이 넘었으면 `401`.
- Google SDK는 캐시한 토큰을 돌려줄 수 있다. 로그아웃 후 다시 로그인하는 등 새 토큰을 받아야 한다.
- 샘플 오디오 규격, 전체 요청 필드, 오류 응답 등 음성 클로닝 전체 API 명세는 [voice-clone.md](voice-clone.md)를 따른다.

## 4. 토큰 검증 규칙 (서버)

| 항목    | Google                                              | 카카오                                   | Apple                                |
| ------- | --------------------------------------------------- | ---------------------------------------- | ------------------------------------ |
| 공개키  | `https://www.googleapis.com/oauth2/v3/certs`        | `https://kauth.kakao.com/.well-known/jwks.json` | `https://appleid.apple.com/auth/keys` |
| `iss`   | `https://accounts.google.com` 또는 `accounts.google.com` | `https://kauth.kakao.com`           | `https://appleid.apple.com`          |
| `aud`   | 웹·iOS 클라이언트 ID (`GOOGLE_CLIENT_IDS`)          | 네이티브 앱 키 (`KAKAO_CLIENT_IDS`)      | 번들 ID (`APPLE_CLIENT_IDS`)         |
| 이름    | `name`                                              | `nickname`                               | 없음 (앱이 `nickname`으로 보낸다)    |

- 서명(RS256), `exp`·`nbf`(허용 오차 60초)를 확인한다.
- `nonce`를 보냈으면 토큰의 `nonce` == SHA-256 hex(원문 nonce)여야 한다. 보내지 않으면 확인하지 않는다.
- 공개키는 캐시하고, 모르는 `kid`가 오면 다시 받는다.

## 5. 회원 규칙

- 회원은 **(공급자, 공급자 사용자 ID `sub`)** 로 식별한다. 한 공급자 계정은 회원 하나에만 연결된다.
- 이메일이 같아도 다른 공급자 계정은 **다른 회원**이다. 자동으로 합치지 않는다.
- 이메일은 참고용이다. 없을 수 있다 (Apple 가린 이메일, 카카오 미동의).
- 닉네임: 요청의 `nickname` → 공급자 토큰의 이름 → `회원` 순. 앞뒤 공백을 지우고 50자로 자른다.
- 등록한 음색이 있으면 탈퇴하기 전에 AI 서비스에서 지운다. 실패하면 탈퇴하지 않고 `502`·`503`·`504`로 응답한다. 회원과 데이터는 그대로이고 다시 요청하면 된다. 먼저 탈퇴하면 음색을 찾을 기록이 없어져 공급자에 남기 때문이다.
- 탈퇴하면 DB가 커밋된 뒤 공급자 연결을 끊는다. 실패해도 탈퇴는 되돌리지 않고 서버 로그로 남긴다.
  - Apple: 로그인 때 `authorizationCode`로 받아 둔 refresh token을 철회 (`/auth/revoke`)
  - 카카오: 어드민 키로 연결 끊기 (`/v1/user/unlink`)
  - Google: 서버는 부르지 않는다. 앱이 로그아웃한다.

## 6. 화면 (앱)

| 화면                        | 동작                                                                         |
| --------------------------- | ---------------------------------------------------------------------------- |
| 온보딩 첫 화면              | 카카오 · Google · Apple(iOS만) 버튼. `SocialButton` 사용                     |
| `/auth`                     | `newMember = true`일 때만. 약관 동의 → 온보딩 설문                           |
| 마이 › 계정                 | 로그인한 공급자 표시 (로고 + "카카오로 로그인")                              |
| 내 목소리로 읽어주기 › 본인 확인 | "{공급자}로 다시 로그인" 버튼 하나. 성공하면 목소리 동의 단계로            |

## 7. 범위 밖 (후속)

- 로그인한 상태에서 다른 공급자 계정을 추가로 연결하기
- 서버가 발급하는 일회용 nonce (재전송 공격 방어 강화)
- 공급자 쪽에서 연결을 끊었을 때 알림 받기 (카카오 연결 끊기 콜백, Apple 서버 알림)
- Android에서 Apple 로그인
