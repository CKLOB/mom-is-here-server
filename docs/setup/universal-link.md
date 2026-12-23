# 초대 유니버설 링크·앱 링크 준비 계획서

코드 밖에서 사람이 해야 하는 일을 정리한다. 서버 작업은 #111.

서버는 `/.well-known/apple-app-site-association`, `/.well-known/assetlinks.json`, `/invite/{code}`를 인증 없이 제공한다. **환경 변수가 비어 있어도 서버는 정상 기동한다.** 도메인이 없으면 `InviteResDto.shareUrl`은 `null`이고, iOS·Android 식별자가 없으면 각 well-known 경로는 `404`를 반환한다.

## 1. HTTPS 도메인 구성 (Vercel 웹 프록시)

iOS 유니버설 링크와 Android 앱 링크는 **유효한 HTTPS(443 포트) 도메인**에서만 동작한다.

별도 브랜드 도메인 없이 초대 링크용 Vercel 웹(`https://mom-is-here-web.vercel.app`, 저장소: `CKLOB/mom-is-here-web`)을 공유 링크 도메인으로 사용한다.

- Vercel 웹의 `vercel.json`이 `/invite/:code`, `/.well-known/apple-app-site-association`, `/.well-known/assetlinks.json` 요청을 API 서버(`https://cklob-api.https.gsmsv.site`)로 그대로 전달(rewrite)한다.
- API 서버 앞단의 `docker-compose.prod.yml` Caddy 프록시는 `/v1/calls*`만 `ai:8000`으로 보내고 `/internal*`은 404로 막고 나머지(`/.well-known/*`, `/invite/*` 포함)는 `app:8080`으로 보낸다.
- 추후 자체 브랜드 도메인으로 옮길 때만 DNS A/AAAA 레코드 연결과 Caddy 443 TLS 설정을 추가한다.

## 2. 개발·운영 서버 환경 변수 (`.env`) 적용 절차

### 2-1. 환경 변수 목록

| 변수 | 값 | 기본값 |
| --- | --- | --- |
| `APP_LINK_BASE_URL` | 공유 링크 기준 주소 (개발 서버: `https://mom-is-here-web.vercel.app`) | 없음 (`shareUrl = null`) |
| `APP_LINK_SCHEME` | 앱 커스텀 스킴 (웹 안내 페이지의 앱 열기 버튼에 사용) | `ummawatda` |
| `APP_LINK_IOS_TEAM_ID` | Apple Team ID (예: `ABCDE12345`). 비우면 `APPLE_TEAM_ID`를 대신 쓴다 | `${APPLE_TEAM_ID:}` |
| `APP_LINK_IOS_BUNDLE_ID` | iOS 번들 ID (예: `com.cklob.momishere`) | 없음 (AASA 404) |
| `APP_LINK_IOS_STORE_URL` | App Store 다운로드 URL | 없음 (버튼 숨김) |
| `APP_LINK_ANDROID_PACKAGE_NAME` | Android 패키지명 (예: `com.cklob.momishere`) | 없음 (assetlinks 404) |
| `APP_LINK_ANDROID_SHA256_FINGERPRINTS` | Play 앱 서명 SHA-256 지문 (쉼표로 여러 개 가능) | 없음 (assetlinks 404) |
| `APP_LINK_ANDROID_STORE_URL` | Google Play 다운로드 URL | 없음 (버튼 숨김) |

### 2-2. 개발 서버에 `APP_LINK_BASE_URL` 적용

1. `#111`이 포함된 최신 서버 이미지가 배포돼 있는지 확인한다 (이전 이미지에서는 `/invite/*`, `/.well-known/*`이 `401`을 반환한다).
2. 서버에 SSH 접속 후 배포 디렉터리(`~/mom-is-here-server`)의 `.env` 파일에 아래 항목을 추가·수정한다.

   ```dotenv
   APP_LINK_BASE_URL=https://mom-is-here-web.vercel.app
   ```

3. 변경한 `.env`가 반영되도록 `app` 컨테이너를 다시 띄운다.

   ```sh
   cd ~/mom-is-here-server
   docker compose -f docker-compose.prod.yml up -d app
   ```

- [ ] 개발 서버 `.env`에 `APP_LINK_BASE_URL=https://mom-is-here-web.vercel.app` 추가 및 `app` 재기동
- [ ] Apple Developer에서 Team ID·번들 ID 확인 후 `.env` 입력 (준비 전까지 AASA는 404가 정상)
- [ ] Google Play Console(앱 무결성)에서 앱 서명 키의 SHA-256 지문 확인 후 `.env` 입력 (준비 전까지 assetlinks는 404가 정상)
- [ ] 스토어 출시 후 `APP_LINK_IOS_STORE_URL`, `APP_LINK_ANDROID_STORE_URL` 입력

## 3. 앱 쪽 설정 (Vercel 도메인 기준)

- [ ] `app.json`에 `ios.associatedDomains: ["applinks:mom-is-here-web.vercel.app"]` 추가
- [ ] `app.json`에 `android.intentFilters` 추가 (`autoVerify: true`, `https`, `mom-is-here-web.vercel.app`, `/invite/`)
- [ ] `/invite/{code}` 및 `ummawatda://invite/{code}`로 들어온 코드를 초대 수락 화면에 연결
- [ ] 네이티브 설정 변경이므로 새 개발/배포 빌드 생성

## 4. 동작 확인

- [ ] `curl -i https://mom-is-here-web.vercel.app/invite/<코드>` → 유효한 코드는 `200 OK` HTML, 없는 코드는 `404`, 만료·처리된 코드는 `410`
- [ ] `curl -i https://mom-is-here-web.vercel.app/.well-known/apple-app-site-association` → iOS 식별자 미설정 시 `404`, 설정 후 `200 OK`, `Content-Type: application/json`, 리다이렉트 없음
- [ ] `curl -i https://mom-is-here-web.vercel.app/.well-known/assetlinks.json` → Android 식별자 미설정 시 `404`, 설정 후 `200 OK`, `Content-Type: application/json`
- [ ] `POST /v1/connections/invites` 응답의 `shareUrl`이 `https://mom-is-here-web.vercel.app/invite/<코드>`로 내려오는지 확인
