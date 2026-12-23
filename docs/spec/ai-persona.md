# 사용자 지정 AI 페르소나 명세

서버와 앱, AI 서비스가 맞춰야 하는 사용자 지정 AI 페르소나 CRUD, 사진 저장·조회, 채팅·통화 연동 규칙과 API 계약이다 (이슈 #150).

## 1. 기본 규칙

- **소유권(접근 제어)**: 모든 조회·수정·삭제·사진 API와 채팅·통화 연동은 로그인한 본인 소유의 페르소나만 허용한다. 타인 소유이거나 존재하지 않는 `personaId`는 존재 여부를 드러내지 않도록 `404 Not Found`를 반환한다.
- **개수 제한**: 회원당 최대 **5개**까지 생성할 수 있다. 5개인 상태에서 생성을 요청하면 `409 Conflict`를 반환한다.
- **필드 제약**:
  - `name` (필수): 앞뒤 공백 제거 후 1~20자.
  - `relationLabel` (필수): 앞뒤 공백 제거 후 1~10자 (예: `엄마`, `아빠`, `할머니`).
  - `traits` (선택): 말버릇·성격·자주 하는 말 등 자유 텍스트. 앞뒤 공백 제거 후 최대 500자. 빈 문자열이면 `null`로 저장한다.
  - `tonePreset` (선택): 기존 `AiStyle` enum (`GENTLE`, `METICULOUS`, `CHEERFUL`, `PRACTICAL`).
- **사진 제약**:
  - 저장소: PostgreSQL `ai_persona_photo` 테이블 `bytea` (자세한 배경과 S3 전환 조건은 [ADR 0022](../adr/0022-ai-persona-photo-storage.md)).
  - 허용 형식: **JPEG, PNG, WEBP**만 허용. 클라이언트의 `Content-Type` 헤더를 신뢰하지 않고 파일 바이트의 **매직 바이트**로 판별한다. 허용되지 않는 형식이나 빈 파일이면 `400 Bad Request`.
  - 최대 크기: **2MB** (`2,097,152` 바이트). 초과 시 `413 Payload Too Large`.
- **개인정보·삭제**:
  - 페르소나 삭제 시 등록된 사진도 함께 삭제한다.
  - 회원 탈퇴(`DELETE /v1/members/me`) 시 `MemberWithdrawnEvent` 리스너와 DB `ON DELETE CASCADE`로 해당 회원의 모든 페르소나와 사진을 즉시 삭제한다.

## 2. 페르소나 API (`/v1/ai-personas`)

모든 엔드포인트는 인증(`Authorization: Bearer <accessToken>`)이 필요하다. 오류 응답 형식은 `{ "status": <HTTP 상태>, "message": "..." }`이다.

### 응답 DTO (`AiPersonaResDto`)

```json
{
  "id": 1,
  "name": "우리 엄마",
  "relationLabel": "엄마",
  "traits": "다정하지만 밥 챙겨 먹으라고 자주 잔소리한다.",
  "tonePreset": "GENTLE",
  "hasPhoto": true,
  "createdAt": "2026-12-21T07:00:00Z",
  "updatedAt": "2026-12-21T07:05:00Z"
}
```

### 2-1. 페르소나 생성

`POST /v1/ai-personas`

요청 본문:

```json
{
  "name": "우리 엄마",
  "relationLabel": "엄마",
  "traits": "다정하지만 밥 챙겨 먹으라고 자주 잔소리한다.",
  "tonePreset": "GENTLE"
}
```

- 응답: `201 Created`, `AiPersonaResDto` (`hasPhoto: false`).
- 오류: `400 Bad Request` (필드 검증 실패), `409 Conflict` (5개 초과).

### 2-2. 내 페르소나 목록 조회

`GET /v1/ai-personas`

- 응답: `200 OK`, `List<AiPersonaResDto>` (생성 순 `createdAt ASC, id ASC`).

### 2-3. 페르소나 단건 조회

`GET /v1/ai-personas/{personaId}`

- 응답: `200 OK`, `AiPersonaResDto`.
- 오류: `404 Not Found` (없거나 타인 소유).

### 2-4. 페르소나 수정

`PATCH /v1/ai-personas/{personaId}`

요청 본문 (모든 필드 선택):

```json
{
  "name": "다정한 엄마",
  "relationLabel": "엄마",
  "traits": "항상 응원해 준다.",
  "tonePreset": "CHEERFUL"
}
```

- 생략한 필드는 기존 값을 유지한다. `name`·`relationLabel`·`traits`는 `null`도 생략으로 본다.
- `tonePreset`에 `null`을 보내면 말투를 지운다. 지우면 회원의 기본 AI 말투를 쓴다.
- `traits`에 빈 문자열(`""`)을 보내면 특징을 비운다(`null`).
- `name`이나 `relationLabel`에 공백만 보내면 `400 Bad Request`.
- 응답: `200 OK`, `AiPersonaResDto`.
- 오류: `400 Bad Request`, `404 Not Found`.

### 2-5. 페르소나 삭제

`DELETE /v1/ai-personas/{personaId}`

- 페르소나와 등록된 사진을 함께 삭제한다.
- 이 페르소나와 나눈 대화는 남고, 대화의 `personaId`만 `null`이 된다.
- 응답: `204 No Content`.
- 오류: `404 Not Found`.

### 2-6. 사진 등록·교체

`PUT /v1/ai-personas/{personaId}/photo`

- `Content-Type: multipart/form-data`, 파트 이름 `photo`.
- 이미 사진이 있으면 교체한다.
- 응답: `200 OK`, `AiPersonaResDto` (`hasPhoto: true`).
- 오류: `400 Bad Request` (빈 파일 또는 JPEG/PNG/WEBP가 아님), `404 Not Found`, `413 Payload Too Large` (2MB 초과).

### 2-7. 사진 조회

`GET /v1/ai-personas/{personaId}/photo`

- 인증 필수, 본인 페르소나만 허용.
- 응답: `200 OK`, 바이너리 본문.
  - `Content-Type`: 매직 바이트로 판별해 저장한 값 (`image/jpeg`, `image/png`, `image/webp`).
  - `Cache-Control: private, no-store`.
- 오류: `404 Not Found` (페르소나가 없거나 타인 소유, 또는 사진 미등록).

### 2-8. 사진 삭제

`DELETE /v1/ai-personas/{personaId}/photo`

- 등록된 사진을 삭제하고 `hasPhoto`를 `false`로 바꾼다. 사진이 이미 없어도 멱등하게 성공한다.
- 응답: `204 No Content`.
- 오류: `404 Not Found` (페르소나가 없거나 타인 소유).

## 3. 채팅 · 통화 연동

### 3-1. 채팅 요청 (`POST /v1/ai-conversations`, `POST /v1/ai-conversations/{conversationId}/messages`)

- 요청 본문(`SendChatMessageReqDto`)에 선택 필드 `personaId: Long?`을 추가한다.
- `personaId`가 주어졌는데 본인 소유가 아니거나 존재하지 않으면 `404 Not Found`를 반환한다.
- `personaId`를 대화에 저장하고 대화 목록과 메시지 응답에 준다. 대화 중간에 상대가 바뀌는 경우는 [AI 대화 목록 명세 1-1절](ai-conversation-list.md)을 따른다 (#255).
- 페르소나에 `tonePreset`이 설정되어 있으면 회원의 기본 AI 말투 대신 `tonePreset`을 `style` 값으로 사용한다.
- AI 서비스 `/v1/chat` 요청 JSON에 아래 선택 필드를 추가한다 (`src/main/openapi/ai-openapi.json` 반영):

```json
{
  "customPersona": {
    "name": "우리 엄마",
    "relationLabel": "엄마",
    "traits": "다정하지만 밥 챙겨 먹으라고 자주 잔소리한다."
  }
}
```

### 3-2. AI 통화 시작 (`POST /v1/ai-calls`)

- 요청 본문(`StartAiCallBodyReqDto`)에 선택 필드 `personaId: Long?`을 추가한다.
- `personaId`가 주어졌는데 본인 소유가 아니거나 존재하지 않으면 `404 Not Found`를 반환한다.
- 페르소나에 `tonePreset`이 설정되어 있으면 `CallContext.style`로 사용한다.
- 기본 음성은 `relationLabel`로 고른다. 아빠·할아버지·오빠처럼 남성 호칭이면 요청의 `persona`와 상관없이 아빠 음성을 쓰고, 나머지는 요청의 `persona`를 따른다.
- 통화 맥락 JSON(`CallContext`, `parentProfile`과 같은 레벨)에 동일한 `customPersona` 객체를 포함한다. `CallTicketIssuer`가 직렬화한 `context` 문자열의 SHA-256이 티켓 `ctxHash`에 자동으로 반영된다.
