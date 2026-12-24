# 음성 클로닝 명세 (AI-05)

서버·앱·AI 서비스가 맞춰야 하는 음성 클로닝(AI-05) 동작과 API 계약이다. 결정 배경은 [ADR 0010](../adr/0010-voice-clone-provider-elevenlabs.md), [ADR 0012](../adr/0012-voice-clone-abuse-guard.md), [ADR 0015](../adr/0015-server-ai-role-split.md), OAuth ID 토큰 검증 규칙은 [oauth-login.md](oauth-login.md)를 따른다.

## 1. 처리 구조와 데이터 보관

```
앱 ── POST /v1/ai-voice/clones/me (multipart) ──▶ server ── POST /v1/voice/clones ──▶ AI 서비스 ── POST /v1/voices/add ──▶ ElevenLabs IVC
```

- 본인 확인(OAuth 재인증), 성인 확인(만 19세 이상), 별도 동의(`VOICE_CLONE`), 합성 횟수 제한은 **server**가 검사한다.
- AI 서비스(`mom-is-here-ai`)는 전달받은 오디오 샘플을 메모리로만 읽어 ElevenLabs 즉시 음성 클로닝(Instant Voice Cloning, IVC) API로 보내고 `voiceId`만 돌려준다.
- **원본 음성 샘플과 생년월일은 server·AI 서비스 어느 쪽에도 디스크·DB·로그에 저장하지 않는다.** server DB에는 `providerVoiceId`만 저장하며 앱에는 노출하지 않는다.

## 2. 샘플 오디오 규격 (`sample`)

### 2-1. 허용 형식 (실제 검증 기준)

server(`AudioUpload.kt`)는 업로드 파트의 **`Content-Type` 헤더**(세미콜론 파라미터 제거·소문자 변환)와 **바이트 크기**만 검사한다. 오디오 코덱·샘플레이트·채널·비트 깊이·재생 길이는 server와 AI 서비스 모두 검사하지 않고 바이트 그대로 ElevenLabs로 전달한다.

| 컨테이너 | 허용 `Content-Type` | 비고 |
| --- | --- | --- |
| MP3 | `audio/mpeg`, `audio/mp3` | ElevenLabs 공식 권장 |
| M4A | `audio/mp4`, `audio/m4a`, `audio/x-m4a` | 모바일 녹음·용량 효율 우수 |
| WAV | `audio/wav`, `audio/x-wav`, `audio/wave` | PCM 데이터에 44바이트 헤더만 붙여 생성 가능 |
| FLAC | `audio/flac`, `audio/x-flac` | |
| OGG | `audio/ogg` | |
| WebM | `audio/webm` | `audio/webm; codecs=opus`처럼 파라미터 포함 가능 |

- `Content-Type`이 비어 있거나 `application/octet-stream` 등 위 목록 밖이면 server가 `415`로 거절한다.
- 파일명(`filename`)이 비어 있으면 server가 `"sample"`로 대체하지만, 확장자가 있는 파일명(예: `sample.wav`, `sample.m4a`, `sample.mp3`)을 보내는 것을 권장한다.

### 2-2. 샘플레이트 · 채널 · 비트 깊이 및 앱 권장 설정

server·AI 서비스·ElevenLabs 모두 특정 샘플레이트·채널·비트 깊이를 강제하지 않는다. ElevenLabs IVC 품질 기준과 10MB 크기 제한을 고려한 권장 설정은 아래와 같다.

1. **ElevenLabs 공식 권장 (용량·품질 균형)**
   - **MP3 (`audio/mpeg`) 192kbps 이상** (최소 128kbps) 또는 **M4A (`audio/mp4` / `audio/m4a`, AAC 128~192kbps)**
   - 44.1kHz 또는 48kHz, 모노(1ch)
   - 1~2분 녹음 시 약 2~3MB로 10MB 상한에 여유가 크다.
2. **PCM 녹음에서 별도 인코더 없이 변환할 때 (WAV)**
   - **WAV (`audio/wav`) 16-bit 리틀엔디언 PCM, 모노(1ch)** — 원시 PCM 앞에 표준 44바이트 WAV 헤더만 붙이면 된다.
   - 단, 비압축 포맷이므로 10MB 상한을 넘지 않도록 샘플레이트와 녹음 길이를 맞춰야 한다.
     - 16kHz 16-bit 모노: 1분 ≈ 1.92MB, 2분 ≈ 3.84MB
     - 24kHz 16-bit 모노: 1분 ≈ 2.88MB, 2분 ≈ 5.76MB
     - 44.1kHz 16-bit 모노: 1분 ≈ 5.29MB, **2분 ≈ 10.58MB (10MB 초과 → `413`)** — 44.1kHz WAV를 쓸 경우 약 1분 50초(≈ 9.7MB) 이하로 제한해야 한다.
   - 참고: ElevenLabs 공식 문서는 비압축 WAV가 MP3(192kbps+) 대비 클론 품질을 더 높이지 않으며 업로드 문제를 일으킬 수 있어 MP3를 우선 권장한다.

### 2-3. 샘플 길이와 파일 크기 상한

| 항목 | 제한 | 적용 주체 | 설명 |
| --- | --- | --- | --- |
| 파일 크기 최소 | 1바이트 이상 | server · AI | 0바이트는 `400` |
| 파일 크기 최대 | **10MB 이하** (`10,485,760` bytes) | server · AI | 초과 시 `413` |
| 요청 전체 크기 최대 | **11MB 이하** | server (Spring multipart) | 파일 10MB + 나머지 필드·경계 오버헤드. 초과 시 `413` |
| 재생 길이 최소 | **최소 10초 이상** (단일 파일 5초 이상, 합산 10초 이상) | ElevenLabs IVC | 본 API는 파일 1개만 받으므로 10초 이상 필요. 너무 짧으면 ElevenLabs가 거절 |
| 재생 길이 권장 | **1~2분** | ElevenLabs IVC | 배경 소음·울림·음악·긴 침묵 없는 단일 화자 발화 |
| 재생 길이 최대 | 강제 상한 없음 (**3분 이하 권장**) | ElevenLabs IVC | 3분 초과는 품질 향상이 적거나 저하 가능. 실질 상한은 파일 크기 10MB |

### 2-4. 샘플에 담는 말 (이슈 #230)

- 샘플에는 화면의 문장 5개를 읽은 녹음을 넣고, 그 뒤에 편하게 말한 녹음을 이어 붙일 수 있다. 편하게 말한 녹음은 선택이다.
- 앱은 녹음 조각을 한 파일로 합쳐 지금처럼 `sample` 하나로 보낸다. 요청 필드는 바뀌지 않는다. server와 AI 서비스는 무엇을 말했는지 검사하지 않는다.
- 앱의 WAV 16kHz 16-bit 모노는 1분에 약 1.92MB다. 합쳐서 3분 이하를 권장하고, 약 5분 27초를 넘으면 10MB를 넘어 `413`이다.
- **편하게 말한 녹음이 있어도 별도 동의, 본인 목소리 확인, 성인 확인, 재인증은 그대로 모두 필요하다.** 앱은 등록 화면에서 직접 녹음한 것만 쓰고, 저장된 파일이나 통화 녹음을 고르게 하지 않는다. 문장 읽기를 건너뛰고 편하게 말한 녹음만 보내게 하지도 않는다.
- 앱은 녹음 전에 두 가지를 알린다. 이름, 주소, 전화번호 같은 개인정보는 말하지 않는다. 다른 사람의 목소리가 들어가지 않게 혼자 녹음한다. 녹음은 공급자(ElevenLabs)로 나간다.

## 3. API

모든 오류 응답 본문은 `{ "status": 400, "message": "..." }` 형식이다. `message`는 내부 구조나 예외 타입을 노출하지 않는 한국어 문장이다.

### 3-1. 내 음색 등록

`POST /v1/ai-voice/clones/me`

- 인증: `Authorization: Bearer <accessToken>`
- `Content-Type`: `multipart/form-data`
- 사전 조건: `VOICE_CLONE` 별도 동의 완료(`POST /v1/consents`), 현재 등록된 음색이 없어야 함(재등록 시 먼저 `DELETE /v1/ai-voice/clones/me` 호출).

#### 요청 필드

| 필드 | 전달 위치 | 필수 | 형식 / 허용 값 | 설명 |
| --- | --- | --- | --- | --- |
| `sample` | multipart 파일 파트 (`@RequestPart("sample")`) | O | 2장의 허용 오디오 형식, 10MB 이하 | 음성 샘플 파일 1개. `Content-Type` 헤더 필수 |
| `reauthProvider` | 쿼리 또는 multipart 텍스트 필드 (`@RequestParam`) | O | `GOOGLE` · `KAKAO` · `APPLE` | 이 회원이 가입한 OAuth 공급자. 대문자 정확히 일치해야 함 |
| `reauthIdToken` | 쿼리 또는 multipart 텍스트 필드 (`@RequestParam`) | O | OIDC ID 토큰 문자열 (JWT) | 해당 공급자로 방금 다시 로그인해 받은 ID 토큰 |
| `birthDate` | 쿼리 또는 multipart 텍스트 필드 (`@RequestParam`) | O | `YYYY-MM-DD` (ISO-8601, 예: `1970-05-15`) | 만 19세 이상 성인 확인용. 저장하지 않음 |
| `selfVoiceConfirmed` | 쿼리 또는 multipart 텍스트 필드 (`@RequestParam`) | O | `true` · `false` | 본인 목소리를 본인이 직접 녹음했는지 확인. `true`여야 통과 |

- `reauthProvider`, `reauthIdToken`, `birthDate`, `selfVoiceConfirmed`는 Spring `@RequestParam`으로 바인딩되므로 URL 쿼리 파라미터와 `multipart/form-data` 텍스트 필드 모두 동작한다.
- **`reauthIdToken`은 민감한 인증 토큰이므로 URL 접근 로그에 남지 않도록 `multipart/form-data` 텍스트 필드로 보내는 것을 권장한다.**

#### 응답 `200`

```json
{
  "registered": true,
  "createdAt": "2026-12-18T00:00:00Z"
}
```

#### 검증 순서와 오류 응답

server는 `sample` 크기·형식 → `VOICE_CLONE` 동의 → `selfVoiceConfirmed` → 성인 여부(`birthDate`) → 재인증(`reauthProvider`, `reauthIdToken`) → 중복 등록 여부 → AI 서비스 호출 순으로 검사한다.

| 상태 | 언제 | 서버 `message` 예시 | 앱 처리 및 표시 기준 |
| --- | --- | --- | --- |
| `400` | `sample`이 0바이트 | `음성 파일이 비어 있습니다.` | 녹음 파일 생성 확인 후 재녹음 안내 |
| `400` | 필수 파트·파라미터 누락 또는 `reauthProvider`·`birthDate`·`selfVoiceConfirmed` 형식 오류 | `birthDate 값의 형식이 올바르지 않습니다.` | 앱 요청 형식 점검(버그). 사용자에게는 일반 오류 안내 |
| `400` | `selfVoiceConfirmed`가 `false` | `본인 목소리를 본인이 직접 녹음했는지 확인해 주세요.` | 본인 목소리 확인 체크 유도(`message` 표시 가능) |
| `401` | 액세스 토큰 만료·누락 | (인증 필터 응답) | 토큰 재발급 시도, 실패 시 로그인 화면 이동 |
| `401` | 재인증 ID 토큰 서명·만료·`iss`·`aud` 불일치 | `로그인 정보를 확인하지 못했습니다. 다시 로그인해 주세요.` | 공급자 재로그인 다시 실행(`message` 표시) |
| `401` | 다른 OAuth 계정으로 재인증 | `가입한 계정으로 다시 로그인해 주세요.` | 가입한 공급자·계정으로 재로그인 안내(`message` 표시) |
| `401` | 재인증 ID 토큰 발급 후 5분 경과(또는 `iat` 없음) | `본인 확인 시간이 지났습니다. 다시 로그인해 주세요.` | 공급자 재로그인 다시 실행(`message` 표시) |
| `403` | `VOICE_CLONE` 별도 동의 미완료 | `VOICE_CLONE 항목에 동의하지 않아 이용할 수 없습니다.` | 음성 클로닝 동의 화면으로 이동 |
| `403` | 만 19세 미만 | `만 19세 이상 성인만 음색을 등록할 수 있습니다.` | 등록 불가 안내(`message` 표시) |
| `409` | 이미 등록한 음색이 있음 | `이미 등록한 음색이 있습니다. 삭제한 뒤 다시 등록해 주세요.` | 기존 음색 삭제 후 재등록 안내(`message` 표시) |
| `413` | `sample` 10MB 초과 또는 요청 전체 11MB 초과 | `음성 파일은 10MB 이하여야 합니다.` | 녹음 시간 단축 또는 압축 포맷(MP3/M4A) 변환 안내(`message` 표시) |
| `415` | 허용 목록 밖의 `Content-Type` | `지원하지 않는 음성 형식입니다. mp3, m4a, wav, webm, ogg, flac 파일을 올려 주세요.` | 앱의 업로드 `Content-Type` 설정 확인 |
| `422` | ElevenLabs가 샘플 거절(길이·품질 부족, 디코딩 불가 등 AI 서비스 재시도 불가 4xx) | `음성 샘플로 음색을 만들 수 없습니다. 조용한 곳에서 10초 이상(권장 1~2분) 다시 녹음해 주세요.` | 재녹음 유도(`message` 그대로 표시 가능) |
| `502` | AI 서비스·공급자 내부 오류(5xx, 401/403 인증 설정 오류) 또는 빈 `voiceId` | `AI 처리에 실패했습니다. 잠시 후 다시 시도해 주세요.` / `음색 처리에 실패했습니다. 잠시 후 다시 시도해 주세요.` | 잠시 후 재시도 안내(`message` 표시) |
| `503` | OAuth 설정 누락·JWKS 조회 실패, AI 서비스 미설정·연결 불가, ElevenLabs 429·5xx | `AI 서비스를 잠시 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.` | 잠시 후 재시도 안내(`message` 표시) |
| `504` | AI 서비스·ElevenLabs 응답 시간 초과 (AI 서비스 30초, server 대기 60초) | `AI 응답이 지연되고 있습니다. 잠시 후 다시 시도해 주세요.` | 잠시 후 재시도 안내(`message` 표시) |

### 3-2. 내 음색 조회 · 삭제

| API | 응답 | 설명 |
| --- | --- | --- |
| `GET /v1/ai-voice/clones/me` | `200` `{ "registered": boolean, "createdAt": Instant \| null }` | 내 음색 등록 여부 조회 |
| `DELETE /v1/ai-voice/clones/me` | `204` | 공급자와 서버에서 음색 삭제. 등록된 음색이 없어도 `204`. `VOICE_CLONE` 동의 철회·회원 탈퇴 시에도 자동 삭제된다. 공급자 삭제가 실패해도 `204` |

- 부모-자녀 연결을 끊어도(`DELETE /v1/connections/{id}`) 등록된 음색은 회원 단위이므로 지워지지 않으며, 부모 본인이 `DELETE /v1/ai-voice/clones/me`로 직접 삭제할 수 있다.
- 직접 삭제·동의 철회·회원 탈퇴는 음색을 바로 쓸 수 없게 한다. 공급자(AI 서비스) 삭제가 실패해도 요청은 성공한다 (이슈 #188).
  - 서버는 한 트랜잭션에서 음색 기록을 지우고 삭제 대기(`voice_deletion`) 기록을 남긴다. 탈퇴는 회원 삭제와 같은 트랜잭션이다.
  - 커밋한 뒤 공급자 삭제를 한 번 시도한다. 성공하면 대기 기록을 지운다.
  - 실패하면 서버가 다시 시도한다. 간격은 2분에서 시작해 두 배씩 늘고 최대 256분이다. 지울 때까지 계속한다. 공급자에 이미 없는 음색은 지운 것으로 본다.
  - 다섯 번 이상 실패하면 오류 로그를 남긴다. 로그에는 음색 ID 대신 대기 기록의 `id`를 남긴다.
  - 대기 기록에는 공급자 음색 ID만 있고 회원 정보는 없다.
  - 철회한 뒤 다시 동의해도 지운 음색은 되살아나지 않는다. 새로 등록해야 한다.
- 등록에 실패해 저장하지 못한 음색도 바로 지운다. 지우지 못하면 같은 방식으로 다시 시도한다.

### 3-3. 연결된 사람의 음색으로 생활 안내 합성

`POST /v1/ai-voice/clones/{ownerId}/speech`

- 인증: `Authorization: Bearer <accessToken>`
- 요청 (`application/json`): `{ "text": "...", "aiMessageId": 123 }` — `text`(최대 1000자)와 `aiMessageId` 중 **하나만** 보낸다.
- 응답 `200` (`audio/mpeg`): MP3 바이너리.
  - `X-Synthetic-Voice: true` (항상 포함. 앱은 재생 시 합성 음성임을 화면에 표시해야 한다.)
  - `X-Voice-Source: CLONED | DEFAULT` (등록 음색 사용 여부. 음색이 없거나 동의가 철회됐거나 부모가 이 자녀의 클론을 껐으면([ai-clone.md](ai-clone.md)) `DEFAULT`로 전환한다.)

#### 합성 오류 응답

| 상태 | 언제 | 서버 `message` | 앱 처리 |
| --- | --- | --- | --- |
| `400` | `text`와 `aiMessageId`를 둘 다 보내거나 둘 다 비움, `text` 1000자 초과 | `text와 aiMessageId 중 하나만 보내 주세요.` | 요청 형식 확인 |
| `403` | 본인이나 연결된 사람이 아닌 `ownerId` 요청 | `연결된 사람의 음색만 사용할 수 있습니다.` | `message` 표시 |
| `403` | 등록한 음색(`CLONED`)으로 자유 텍스트(`text`) 요청 | `등록한 음색은 받은 AI 안내 답변(aiMessageId)만 읽을 수 있습니다.` | AI 답변 메시지(`aiMessageId`)로만 요청 |
| `404` | 존재하지 않거나 다른 사람이 받은 `aiMessageId` | (ChatService 404 응답) | `message` 표시 |
| `422` | 읽을 문장이 2000자 초과 | `읽을 문장은 2000자 이하여야 합니다.` | `message` 표시 |
| `422` | 금지 표현 차단 (`CONTENT_BLOCKED`) | `요청한 내용은 처리할 수 없습니다. 내용을 바꿔 다시 시도해 주세요.` | `message` 표시 |
| `429` | 최근 24시간 등록 음색 합성 한도 초과 (요청자별 기본 30회 · 음색 소유자별 기본 100회) | `등록한 음색으로 합성할 수 있는 하루 횟수를 넘었습니다. 잠시 뒤 다시 시도해 주세요.` | 기본 음성으로 자동 전환하지 않고 거절. `message` 표시 |
| `502` · `503` · `504` | AI 서비스·ElevenLabs 오류 또는 타임아웃 | `AI 처리에 실패했습니다.` / `AI 서비스를 잠시 사용할 수 없습니다.` / `AI 응답이 지연되고 있습니다.` | 잠시 후 재시도 안내(`message` 표시) |

### 3-4. 음색을 쓸 수 있는지 조회

`GET /v1/ai-voice/clones/{ownerId}`

앱이 등록한 음색으로 만든 음성을 저장했을 때 지워야 하는지 확인한다(#301). 합성하지 않고 합성 횟수에도 세지 않는다. 순서는 [저장한 음성 지우기](ai-action.md#저장한-음성-지우기)에 있다.

```json
{ "usable": true, "createdAt": "2026-12-18T00:00:00Z" }
```

- `usable`은 3-3에서 `CLONED`로 읽을 수 있는 때와 같다. 음색이 없거나, 동의를 철회했거나, 이 자녀의 클론을 껐으면 `false`이고 `createdAt`은 `null`이다. 이유는 알려 주지 않는다.
- `createdAt`은 음색을 등록한 시각이다. 지우고 다시 등록하면 바뀐다. 전에 저장한 음성은 지운 음색으로 만든 것이므로 값이 다르면 지운다.
- 본인이나 연결된 사람이 아니면 `403`이다. 연결을 끊었거나 그 사람이 탈퇴했을 때도 같다.

### 3-5. 등록한 음색이 읽는 글

등록한 음색은 요청자가 받은 AI 답변(3-3), 통화의 답변, server가 정해 둔 깨우는 말([알람의 목소리](ai-action.md#알람의-목소리))만 읽는다. 모두 3-3의 하루 한도를 함께 쓴다.

## 4. 재인증 토큰 검증 규칙 (Google · 카카오 · Apple)

`POST /v1/ai-voice/clones/me`의 `reauthProvider`·`reauthIdToken`은 `AuthServiceImpl.verifyReauthentication`에서 검증한다.

- **유효 시간 (`reauthMaxAge`)**: 기본 **5분** (`oauth.reauth-max-age`, 환경 변수 `OAUTH_REAUTH_MAX_AGE`, 기본값 `5m`).
  - ID 토큰의 `iat`(발급 시각) 클레임이 `현재 시각 - 5분` 이상이어야 한다. `iat`가 없거나 5분을 넘겼으면 `401`.
- **서명 · 클레임 검증**: RS256 서명(공급자 JWKS), `iss`, `aud`, `exp`·`nbf`(허용 오차 60초)는 로그인 검증([oauth-login.md §4](oauth-login.md#4-토큰-검증-규칙-서버))과 동일하다.
- **계정 일치 확인**: 토큰의 `(provider, sub)`가 현재 로그인한 회원의 `oauth_account`와 일치해야 한다. 다르면 `401`.
- **nonce 검증 여부**: **검증하지 않는다.** 등록 API는 `nonce` 파라미터를 받지 않으며, 서버도 `rawNonce = null`로 검증을 호출하므로 토큰의 `nonce` 클레임을 확인하지 않는다. 공급자 SDK가 `nonce`를 넣어 발급하더라도 무시하고 통과한다.
- **Google SDK 주의**: Google SDK는 캐시된 이전 ID 토큰을 돌려줄 수 있어 `iat`가 5분을 넘겨 `401`이 발생할 수 있다. 재인증 직전에 로그아웃하거나 새 토큰 발급을 강제해 최신 ID 토큰을 받아야 한다.
