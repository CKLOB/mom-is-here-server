# OAuth 로그인 준비 계획서 (Google · 카카오 · Apple)

코드 밖에서 사람이 해야 하는 일을 정리한다. 동작·API 명세는 [spec/oauth-login.md](../spec/oauth-login.md), 결정 배경은 [ADR 0013](../adr/0013-oauth-only-login.md), 서버 작업은 #72, 앱 화면은 CKLOB/mom-is-here-app#9.

- 서버 PR: 로그인 API, 토큰 검증, 탈퇴 시 연결 끊기까지 끝났다. **아래 값이 들어가야 실제로 로그인된다.**
- 앱 PR: 화면(퍼블리싱)만 바꿨다. SDK 연동과 API 연결은 5단계에서 한다.

## 한눈에 보기

| 순서 | 할 일                                            | 누가          | 막히는 것                |
| ---- | ------------------------------------------------ | ------------- | ------------------------ |
| 1    | 번들 ID·패키지명 확정, EAS 프로젝트·서명 키 준비 | 앱            | 2~4 전부                 |
| 2    | Google Cloud OAuth 클라이언트 3개                | 앱 + 서버     | Google 로그인            |
| 3    | 카카오 개발자 앱, OIDC 켜기, 어드민 키           | 앱 + 서버     | 카카오 로그인·탈퇴       |
| 4    | Apple Developer: 기능 켜기, 키(.p8) 발급         | 계정 관리자   | Apple 로그인·탈퇴        |
| 5    | 앱 SDK 연동과 API 연결                           | 앱            | 실제 로그인              |
| 6    | 서버 환경 변수, DB 마이그레이션                  | 서버          | 배포                     |
| 7    | 약관·개인정보처리방침·스토어 심사 자료 수정      | 기획          | 출시                     |
| 8    | 기기 테스트                                      | 전원          | 출시                     |

## 1. 앱 식별자와 빌드 준비

공급자 콘솔 등록에 모두 필요하므로 가장 먼저 정한다. 나중에 바꾸면 콘솔 등록을 전부 다시 해야 한다.

- [ ] iOS 번들 ID 확정 (예: `com.cklob.ummawatda`). `app.json`의 `expo.ios.bundleIdentifier`에 넣는다.
- [ ] Android 패키지명 확정 (iOS와 같게 두는 것을 권한다). `expo.android.package`에 넣는다.
- [ ] EAS 프로젝트 연결(`eas init`), `eas.json` 작성 (development · preview · production 프로필).
- [ ] Android 서명 키 SHA-1 지문 모으기. Google·카카오 등록에 쓴다.
  - EAS가 관리하는 업로드 키: `eas credentials` → Android → 지문 확인
  - Play 스토어 앱 서명 키: Play Console → 앱 무결성 → 앱 서명 키 인증서
  - 디버그 키(로컬 `expo run:android`): `~/.android/debug.keystore`
  - **세 지문을 모두 등록해야** 개발 빌드, 내부 테스트, 스토어 빌드에서 모두 로그인된다.
- [ ] 세 SDK 모두 네이티브 코드라 **Expo Go에서는 로그인이 안 된다.** 팀원 기기에 개발 빌드(`eas build --profile development`)를 설치한다.

## 2. Google

[Google Cloud Console](https://console.cloud.google.com/) → API 및 서비스

- [ ] 프로젝트 만들기 (팀 공용 계정 소유로)
- [ ] OAuth 동의 화면(Google 인증 플랫폼 → 브랜딩)
  - 앱 이름 "엄마왔다", 지원 이메일, 로고, 개인정보처리방침·약관 URL (7단계에서 만든 URL)
  - 범위: `openid`, `email`, `profile`만. 민감 범위가 없으면 검수 부담이 작다.
  - 게시 상태를 **프로덕션**으로 바꾸기 전까지는 테스트 사용자로 등록한 계정만 로그인된다.
- [ ] OAuth 클라이언트 ID 3개 만들기
  - **웹 애플리케이션**: 앱 SDK의 `webClientId`로 쓴다. Android에서 받은 ID 토큰의 `aud`가 이 값이 된다.
  - **iOS**: 번들 ID 입력. iOS ID 토큰의 `aud`가 이 값이다. 역방향 클라이언트 ID(`com.googleusercontent.apps...`)를 URL scheme으로 앱 설정에 넣는다.
  - **Android**: 패키지명 + 1단계 SHA-1 지문(지문마다 하나씩 만든다).
- [ ] 서버 환경 변수 `GOOGLE_CLIENT_IDS`에 **웹 + iOS 클라이언트 ID**를 쉼표로 넣는다. (Android 클라이언트 ID는 토큰의 aud로 오지 않는다. 함께 넣어도 문제는 없다.)

## 3. 카카오

[카카오 디벨로퍼스](https://developers.kakao.com/) → 내 애플리케이션

- [ ] 애플리케이션 추가 (팀 공용 계정 소유로, 팀원을 멤버로 초대)
- [ ] 플랫폼 등록
  - iOS: 번들 ID
  - Android: 패키지명 + **키 해시**(1단계 SHA-1 지문을 Base64로 바꾼 값, 지문마다 하나씩)
- [ ] 카카오 로그인 → 활성화 **ON**
- [ ] 카카오 로그인 → **OpenID Connect 활성화 ON** (서버는 ID 토큰으로 검증하므로 필수)
- [ ] 동의항목
  - 닉네임: 필수 동의 (가입할 때 이름으로 쓴다)
  - 카카오계정(이메일): 선택. 쓰려면 **비즈 앱 전환**(사업자 정보 또는 개인 개발자 비즈 앱)이 먼저 필요하다. 서버는 이메일이 없어도 동작한다.
- [ ] 앱 키 확인
  - **네이티브 앱 키**: 앱 SDK 설정에 넣고, 서버 `KAKAO_CLIENT_IDS`에도 넣는다 (ID 토큰의 `aud`).
  - **어드민 키**: 서버 `KAKAO_ADMIN_KEY`에만 넣는다. 탈퇴할 때 연결 끊기에 쓴다. **앱 코드·깃에 절대 넣지 않는다.**
- [ ] 카카오 로그인 → 고급 → 연결 끊기 알림 콜백은 지금 쓰지 않는다 (사용자가 카카오 쪽에서 끊어도 우리 회원은 남는다. 필요하면 후속 작업).
- [ ] 출시 전: 앱 아이콘, 서비스 이름, 개인정보처리방침 URL 등록. 카카오 로그인 검수가 필요한 항목이 있으면 신청한다.

## 4. Apple

[Apple Developer](https://developer.apple.com/account) (Account Holder 또는 Admin 권한 필요)

- [ ] Apple Developer Program 가입 상태 확인 (연 $99, 팀 명의)
- [ ] Certificates, Identifiers & Profiles → Identifiers → 앱 App ID에서 **Sign in with Apple** 켜기
  - Expo는 `app.json`에 `ios.usesAppleSignIn: true`를 넣으면 EAS 빌드 때 이 기능을 맞춰 준다.
- [ ] Keys → 새 키 → **Sign in with Apple** 체크 → 위 App ID 연결 → `.p8` 다운로드
  - `.p8`은 **한 번만 내려받을 수 있다.** 팀 비밀 저장소(1Password 등)에 바로 보관한다.
  - Key ID(10자)와 Team ID(10자, 계정 우측 상단 Membership)를 같이 기록한다.
- [ ] 서버 환경 변수
  - `APPLE_CLIENT_IDS`: 번들 ID (첫 값이 번들 ID여야 한다)
  - `APPLE_TEAM_ID`, `APPLE_KEY_ID`
  - `APPLE_PRIVATE_KEY`: `.p8` 파일 내용 전체. 한 줄로 넣어야 하면 줄바꿈을 `\n`으로 바꿔 넣어도 된다.
  - `APPLE_REFRESH_TOKEN_KEY`: Apple refresh token을 DB에 암호화해 넣는 AES-256 키. 32바이트 난수의 base64다.
    - 만들기: `openssl rand -base64 32` (운영·스테이징에 서로 다른 값을 쓴다)
    - 비어 있으면 로그인은 되지만 refresh token을 저장하지 않는다. 그 회원은 **탈퇴할 때 Apple 연결 철회를 못 한다.**
    - 32바이트 base64가 아니면 서버가 시작하지 않는다.
    - 키를 바꾸거나 잃으면 이미 저장한 값은 복호화하지 못한다. 그 회원이 Apple로 다시 로그인하면 새 키로 다시 저장된다.
  - 이 셋이 없어도 로그인은 되지만 **탈퇴할 때 Apple 연결 철회를 못 한다.** 심사 기준 5.1.1(v) 위반이라 출시 전에는 반드시 넣는다.
- [ ] Android에서는 Apple 로그인 버튼을 숨겼다. Android에서도 Apple 로그인이 필요해지면 Services ID와 웹 리다이렉트 흐름을 따로 만들어야 한다 (지금 범위 밖).

## 5. 앱 SDK 연동 (앱 레포 후속 PR)

앱 PR은 화면만 바꿨다. 아래는 다음 PR에서 한다. 라이브러리를 넣기 전에 `package.json`의 Expo SDK 버전(지금 58)에 맞는 문서를 다시 확인하고 `npx expo install`로 설치한다.

- [ ] 후보 라이브러리 (설치 전 SDK 58 호환·Expo 설정 플러그인 여부 확인)
  - Apple: `expo-apple-authentication` (Expo 모듈)
  - Google: `@react-native-google-signin/google-signin`
  - 카카오: `@react-native-seoul/kakao-login` (설정 플러그인으로 네이티브 앱 키 주입)
- [ ] 로그인 흐름
  1. 원문 nonce를 만들고(`expo-crypto` 무작위 값), SHA-256 hex를 공급자 SDK에 넘긴다.
  2. SDK로 로그인해 **ID 토큰**을 받는다 (카카오는 OIDC가 켜져 있어야 `idToken`이 온다).
  3. `POST /v1/auth/oauth/login` 본문: `{ provider: "GOOGLE" | "KAKAO" | "APPLE", idToken, nonce(원문), nickname?, authorizationCode?(Apple만) }`
     - Apple은 이름을 **처음 로그인할 때 한 번만** 앱에 준다. 그때 `nickname`으로 보낸다.
  4. 응답 `{ accessToken, refreshToken, newMember }`. 토큰은 `expo-secure-store`에 보관한다 (AsyncStorage 금지).
  5. `newMember`가 true면 약관 동의(`/auth`) → 온보딩, false면 홈으로.
- [ ] 음성 등록 본인 확인: 같은 공급자로 다시 로그인해 새 ID 토큰을 받아 `reauthProvider`, `reauthIdToken`으로 보낸다. **5분 안에 발급된 토큰만** 받는다. Google은 SDK가 캐시한 토큰을 줄 수 있으니 로그아웃 후 다시 로그인하거나 새 토큰을 강제로 받는다.
- [ ] 로그아웃: 서버 `/v1/auth/logout` + 각 SDK 로그아웃. 탈퇴: `DELETE /v1/members/me` 후 SDK 로그아웃.
- [ ] 401이 오면 `/v1/auth/token/reissue`로 한 번 재발급하고, 그것도 실패하면 로그인 화면으로.

## 6. 서버 배포

- [ ] 환경 변수 등록 (운영·스테이징 각각)

  | 변수                                           | 값                            | 비밀 여부 |
  | ---------------------------------------------- | ----------------------------- | --------- |
  | `GOOGLE_CLIENT_IDS`                            | 웹, iOS 클라이언트 ID         | 공개 가능 |
  | `KAKAO_CLIENT_IDS`                             | 네이티브 앱 키                | 공개 가능 |
  | `KAKAO_ADMIN_KEY`                              | 어드민 키                     | **비밀**  |
  | `APPLE_CLIENT_IDS`                             | 번들 ID                       | 공개 가능 |
  | `APPLE_TEAM_ID`, `APPLE_KEY_ID`                | Team ID, Key ID               | 공개 가능 |
  | `APPLE_PRIVATE_KEY`                            | `.p8` 내용                    | **비밀**  |
  | `APPLE_REFRESH_TOKEN_KEY`                      | `openssl rand -base64 32` 값  | **비밀**  |
  | `OAUTH_REAUTH_MAX_AGE` (선택)                  | 기본 `5m`                     |           |

- [ ] 서버가 바깥으로 HTTPS 요청을 보낼 수 있어야 한다: `www.googleapis.com`, `kauth.kakao.com`, `kapi.kakao.com`, `appleid.apple.com`
- [ ] DB 마이그레이션 `V35__switch_member_to_oauth.sql`이 적용된다. `member.password_hash`가 지워지고, **기존 이메일 가입 회원은 로그인할 수 없게 된다.** 개발·스테이징 DB의 테스트 회원은 지워도 되는지 팀에서 확인 후 정리한다.
- [ ] DB 마이그레이션 `V36__encrypt_apple_refresh_token.sql`이 적용된다. 평문으로 저장된 기존 Apple refresh token은 지워진다. 그 회원이 Apple로 다시 로그인하면 암호화된 값으로 다시 저장된다.
- [ ] 다른 열린 PR과 마이그레이션(V32)·ADR(0011) 번호가 겹치지 않는지 머지 순서에 맞춰 확인한다.

## 7. 약관·개인정보·스토어

- [ ] 개인정보처리방침 수정: 수집 항목에서 휴대폰 번호 삭제, **소셜 로그인 제공자에게 받는 정보**(공급자 사용자 ID, 이메일(선택), 이름/닉네임) 추가, 보관 기간, 탈퇴 시 공급자 연결 해제 안내
- [ ] 개인정보처리방침·이용약관을 공개 URL로 게시 (Google 동의 화면, 카카오, App Store 모두 요구)
- [ ] App Store Connect: 앱 개인정보 라벨 갱신(연락처 정보 → 이메일, 식별자 → 사용자 ID)
- [ ] App Store 심사 메모: 앱 안에서 계정 삭제 경로(마이 → 회원 탈퇴) 안내
- [ ] Google Play: 데이터 보안 양식 갱신, 계정 삭제 안내 웹페이지 URL 등록

## 8. 테스트 체크리스트

- [ ] iOS 실기기: 카카오(앱 설치/미설치 둘 다), Google, Apple 로그인 → 신규면 약관·온보딩, 재로그인이면 홈
- [ ] Android 실기기: 카카오, Google (개발 빌드·내부 테스트 빌드 각각 — 서명 키가 다르다)
- [ ] Apple "이메일 가리기"로 가입해도 로그인되는지
- [ ] 같은 이메일의 Google·카카오 계정이 **서로 다른 회원**으로 만들어지는지 (의도된 동작)
- [ ] 탈퇴 후: 카카오 계정 설정의 연결된 서비스에서 앱이 사라지는지, iPhone 설정 → Apple ID → Apple로 로그인에서 앱이 사라지는지
- [ ] 음성 등록 본인 확인: 다른 계정으로 다시 로그인하면 거부되는지
- [ ] 공급자 환경 변수를 비운 상태에서 그 공급자로 로그인하면 503과 안내 문구가 나오는지
