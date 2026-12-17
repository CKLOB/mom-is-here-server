# 초대 유니버설 링크·앱 링크 준비 계획서

코드 밖에서 사람이 해야 하는 일을 정리한다. 서버 작업은 #111.

서버는 `/.well-known/apple-app-site-association`, `/.well-known/assetlinks.json`, `/invite/{code}`를 인증 없이 제공한다. **환경 변수가 비어 있어도 서버는 정상 기동한다.** 도메인이 없으면 `InviteResDto.shareUrl`은 `null`이고, iOS·Android 식별자가 없으면 각 well-known 경로는 `404`를 반환한다.

## 1. HTTPS 도메인 및 Caddy TLS 설정

iOS 유니버설 링크와 Android 앱 링크는 **유효한 HTTPS(443 포트) 도메인**에서만 동작한다.

- `docker-compose.prod.yml`의 Caddy 프록시는 `/v1/calls*`만 `ai:8000`으로 보내고 나머지(`/.well-known/*`, `/invite/*` 포함)는 이미 `app:8080`으로 보낸다.
- [ ] 서비스 도메인 확보 및 서버 IP로 DNS A/AAAA 레코드 연결
- [ ] `docker-compose.prod.yml`의 `proxy` 포트를 `80:80`, `443:443`으로 열고, Caddyfile의 `:80`을 실제 도메인으로 변경해 자동 TLS 활성화

## 2. 서버 환경 변수 (`.env`)

| 변수 | 값 | 기본값 |
| --- | --- | --- |
| `APP_LINK_BASE_URL` | 공유 링크 기준 주소 (예: `https://ummawatda.com`) | 없음 (`shareUrl = null`) |
| `APP_LINK_SCHEME` | 앱 커스텀 스킴 (웹 안내 페이지의 앱 열기 버튼에 사용) | `ummawatda` |
| `APP_LINK_IOS_TEAM_ID` | Apple Team ID (예: `ABCDE12345`). 비우면 `APPLE_TEAM_ID`를 대신 쓴다 | `${APPLE_TEAM_ID:}` |
| `APP_LINK_IOS_BUNDLE_ID` | iOS 번들 ID (예: `com.cklob.momishere`) | 없음 (AASA 404) |
| `APP_LINK_IOS_STORE_URL` | App Store 다운로드 URL | 없음 (버튼 숨김) |
| `APP_LINK_ANDROID_PACKAGE_NAME` | Android 패키지명 (예: `com.cklob.momishere`) | 없음 (assetlinks 404) |
| `APP_LINK_ANDROID_SHA256_FINGERPRINTS` | Play 앱 서명 SHA-256 지문 (쉼표로 여러 개 가능) | 없음 (assetlinks 404) |
| `APP_LINK_ANDROID_STORE_URL` | Google Play 다운로드 URL | 없음 (버튼 숨김) |

- [ ] Apple Developer에서 Team ID·번들 ID 확인 후 `.env` 입력
- [ ] Google Play Console(앱 무결성)에서 앱 서명 키의 SHA-256 지문 확인 후 `.env` 입력
- [ ] 스토어 출시 후 `APP_LINK_IOS_STORE_URL`, `APP_LINK_ANDROID_STORE_URL` 입력

## 3. 앱 쪽 설정 (도메인 확정 후)

- [ ] `app.json`에 `ios.associatedDomains: ["applinks:<도메인>"]` 추가
- [ ] `app.json`에 `android.intentFilters` 추가 (`autoVerify: true`, `https`, `<도메인>`, `/invite/`)
- [ ] `/invite/{code}` 및 `ummawatda://invite/{code}`로 들어온 코드를 초대 수락 화면에 연결
- [ ] 네이티브 설정 변경이므로 새 개발/배포 빌드 생성

## 4. 동작 확인

- [ ] `curl -i https://<도메인>/.well-known/apple-app-site-association` → `200 OK`, `Content-Type: application/json`, 리다이렉트 없음
- [ ] `curl -i https://<도메인>/.well-known/assetlinks.json` → `200 OK`, `Content-Type: application/json`
- [ ] `curl -i https://<도메인>/invite/<코드>` → 유효한 코드는 `200 OK` HTML, 없는 코드는 `404`, 만료·처리된 코드는 `410`
- [ ] `POST /v1/connections/invites` 응답의 `shareUrl`이 `https://<도메인>/invite/<코드>`로 내려오는지 확인
