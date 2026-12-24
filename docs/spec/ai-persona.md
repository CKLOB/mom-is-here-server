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
  - `voiceKey` (선택): 통화에 쓸 기본 목소리의 키. 2-9의 목록에 있는 값만 받는다. 없으면 `null`이고 기본 음성으로 통화한다 (이슈 #230).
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
  "voiceKey": "mom-warm",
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
  "tonePreset": "GENTLE",
  "voiceKey": "mom-warm"
}
```

- 응답: `201 Created`, `AiPersonaResDto` (`hasPhoto: false`).
- 오류: `400 Bad Request` (필드 검증 실패, 목록에 없는 `voiceKey`), `409 Conflict` (5개 초과).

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
  "tonePreset": "CHEERFUL",
  "voiceKey": "mom-warm"
}
```

- 생략한 필드는 기존 값을 유지한다. `name`·`relationLabel`·`traits`는 `null`도 생략으로 본다.
- `tonePreset`에 `null`을 보내면 말투를 지운다. 지우면 회원의 기본 AI 말투를 쓴다.
- `traits`에 빈 문자열(`""`)을 보내면 특징을 비운다(`null`).
- `voiceKey`에 빈 문자열(`""`)을 보내면 기본 음성으로 되돌린다(`null`). 목록에 없는 값이면 `400 Bad Request`다.
- `relationLabel`을 엄마 쪽에서 아빠 쪽으로, 또는 반대로 바꾸면서 `voiceKey`를 생략하면 어울리지 않는 목소리는 기본 음성으로 돌아간다. 같은 쪽 관계(엄마 → 할머니)로 바꾸면 유지한다.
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

### 2-9. 고를 수 있는 기본 목소리 목록

`GET /v1/ai-voice/defaults?relationLabel=할머니`

- 인증 필수. `relationLabel`(선택)을 주면 그 관계에 어울리는 목소리만 돌려준다.
- `relationLabel`을 엄마·아빠·형오빠·누나언니·할머니·할아버지 여섯 갈래로 가른다(이슈 #303). "할아버지"가 "아버"를 품고 있어도 조부모로 먼저 본다. 어디에도 안 맞으면 `MOM`이다.
- 그 갈래로 나눠 둔 목소리(`relation`)가 있으면 그것만 돌려준다. 없으면 지금처럼 `persona`(엄마는 `MOM`, 아빠·할아버지·형오빠는 `DAD`, 누나언니·할머니는 `MOM`)로만 거른다. 생략하면 모두 돌려준다.
- 응답: `200 OK`

```json
[
  { "key": "mom-warm", "persona": "MOM", "relation": null, "name": "포근한 목소리", "previewUrl": "https://cdn.example.com/mom-warm.mp3" },
  { "key": "grandma-warm", "persona": "MOM", "relation": "GRANDMA", "name": "포근한 할머니 목소리", "previewUrl": null }
]
```

- `relation`은 형오빠·누나언니·할머니·할아버지로 나눠 두지 않은 목소리면 `null`이다.

- 목소리는 서버 설정으로 더한다 ([ai-service.md](../setup/ai-service.md)). 설정이 없으면 빈 배열이고, 앱은 고르는 화면을 숨긴다.
- `previewUrl`은 인증 없이 바로 재생하는 파일 주소다. 준비되지 않았으면 `null`이다.
- 공급자 음성 ID는 응답에 넣지 않는다.
- 저장할 때는 목록에 있는지만 본다. "선배"처럼 성별을 알 수 없는 호칭도 있어 `DAD` 목소리를 고르는 것을 막지 않는다.
- 설정에서 뺀 목소리를 고른 페르소나는 `voiceKey`가 `null`로 보이고 기본 음성으로 통화한다.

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
- 기본 음성은 `relationLabel`로 고른다. 엄마·아빠·형오빠·누나언니·할머니·할아버지 여섯 갈래로 가르고(2-9절과 같은 분류), 요청의 `persona`와 다른 쪽(예: 아빠·할아버지·형오빠)이면 그 쪽 `persona`를 쓴다.
- 통화 음성은 다음 순서로 고른다 (이슈 #230, #303).

| 순서 | 음성 | 티켓 `voiceId` | 티켓 `voiceSource` | 응답 `voiceSource` | "합성 음성" 안내 |
| --- | --- | --- | --- | --- | --- |
| 1 | `voiceOwnerId`가 등록하고 동의한 음색 | 있음 | `cloned` | `CLONED` | 한다 |
| 2 | 페르소나에 고른 `voiceKey` | 있음 | `default` | `DEFAULT` | 하지 않는다 |
| 3 | 그 관계(`relation`)로 나눠 둔 첫 번째 기본 목소리 | 있음 | `default` | `DEFAULT` | 하지 않는다 |
| 4 | 위의 기본 음성(`CALL_MOM_VOICE_ID`·`CALL_DAD_VOICE_ID`) | 없음 | 없음 | `DEFAULT` | 하지 않는다 |

- 부모가 동의를 철회했거나 음색을 지웠으면 1을 건너뛴다. AI 통화임을 밝히는 안내는 언제나 한다.
- 3은 페르소나가 있을 때만 본다. 그 관계로 나눠 둔 목소리가 없으면 4로 간다.
- AI 서비스는 `voiceId`가 있는데 `voiceSource`가 없으면 등록한 음색으로 보고 안내한다. 옛 서버가 만든 티켓이 그렇다.
- 2·3의 음성 ID가 회원이 등록했거나 삭제를 기다리는 음색이면 설정 실수다. 서버는 그 음성을 쓰지 않고 다음 순서로 말하며 오류 로그를 남긴다.
- 통화 시작 응답의 `voiceSource`가 `CLONED`면 앱은 통화 화면에 합성 음성임을 표시한다.
- 통화 맥락 JSON(`CallContext`, `parentProfile`과 같은 레벨)에 동일한 `customPersona` 객체를 포함한다. `CallTicketIssuer`가 직렬화한 `context` 문자열의 SHA-256이 티켓 `ctxHash`에 자동으로 반영된다.
