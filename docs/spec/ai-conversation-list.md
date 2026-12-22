# AI 대화 목록 조회 · 삭제 명세

서버와 앱이 맞춰야 하는 AI 대화("지난 대화") 목록 조회·삭제 규칙과 API 계약이다 (이슈 #118).

## 1. 보관 기간 및 표시 규칙

- 기본 보관 기간은 **90일**이다 (`AI_CHAT_RETENTION_DAYS`, 기본값 `90`).
- 마지막 활동 시각(`lastMessageAt`)이 조회 시점 기준 보관 기간(90일)을 지난 대화는 목록에서 제외한다.
- **제목(`title`)**: 첫 사용자 질문의 공백·줄바꿈을 한 칸으로 정리해 최대 50자까지 저장한다. 이어 질문해도 첫 제목을 유지한다.
- **미리보기(`lastMessagePreview`)**: 마지막 메시지의 공백·줄바꿈을 한 칸으로 정리해 최대 100자까지 저장한다. 한 줄 말줄임은 클라이언트가 처리한다.
- **부모 클론 출처(`cloneId`)**: 마지막 AI 답변에 쓴 부모 클론 ID를 내려준다. 기본 엄빠 대화이거나, 클론이 해제됐거나, 부모·자녀의 클론 동의가 철회됐거나, 부모 연결이 끊긴 경우(#64) `null`로 내려준다. 부모-자녀 연결을 끊으면(`DELETE /v1/connections/{id}`) 해당 쌍의 부모 클론(`parent_clone`)과 인터뷰 답변·프로필도 함께 삭제된다(#157).
- **접근 제어**: 로그인한 회원 본인의 대화만 조회·삭제할 수 있다. 타인 소유이거나 존재하지 않는 대화는 존재 여부를 드러내지 않도록 `404 Not Found`로 응답한다.

## 2. API

모든 엔드포인트는 인증(`Authorization: Bearer <accessToken>`)이 필요하다. 오류 응답 형식은 `{ "status": 404, "message": "..." }`이다.

### 2-1. 대화 목록 조회

`GET /v1/ai-conversations?cursor={cursor}&size={size}`

| 쿼리 파라미터 | 필수 | 기본값 | 설명 |
| --- | --- | --- | --- |
| `cursor` | | 없음 | 이전 응답의 `nextCursor` (불투명 문자열 커서). 비어 있으면 첫 페이지부터 조회한다. 형식이 잘못되면 `400 Bad Request`. |
| `size` | | `20` | 페이지 크기. `1` ~ `100`. 범위를 벗어나면 `400 Bad Request`. |

응답 `200 OK`

```json
{
  "items": [
    {
      "conversationId": 30,
      "title": "흰옷에 묻은 김치 국물은 어떻게 빼요?",
      "lastMessagePreview": "찬물로 먼저 헹군 뒤 주방세제를 살짝 문질러 보세요.",
      "lastMessageAt": "2026-12-18T00:00:00Z",
      "cloneId": 7
    },
    {
      "conversationId": 20,
      "title": "수건 냄새 없애는 법",
      "lastMessagePreview": "과탄산소다를 따뜻한 물에 풀어 30분 정도 담가 두세요.",
      "lastMessageAt": "2026-12-17T12:30:00Z",
      "cloneId": null
    }
  ],
  "nextCursor": "MTc2NTk3NDYwMDowOjIw",
  "hasNext": true
}
```

- 최근 활동 순(`lastMessageAt DESC, conversationId DESC`)으로 정렬한다.
- 마지막 페이지이면 `hasNext`는 `false`, `nextCursor`는 `null`이다.
- 앱의 "오늘 / 11월 28일" 같은 날짜 표시는 `lastMessageAt`(UTC ISO-8601)을 기준으로 클라이언트가 변환한다.

### 2-2. 대화 삭제

`DELETE /v1/ai-conversations/{conversationId}`

- 본인 소유의 대화와 해당 대화의 모든 메시지(`ai_message`)를 함께 삭제한다.
- 본인 소유가 아니거나 존재하지 않는 `conversationId`면 `404 Not Found`를 반환한다.

응답 `204 No Content`

## 3. AI 통화가 이어받는 대화

`POST /v1/ai-calls`는 최근 대화를 통화 맥락 `CallContext.history`에 넣는다 (이슈 #178). 앱은 바꿀 것이 없다.

- 보관 기간 안의 본인 대화 중 이번 통화와 `cloneId`가 같은 가장 최근 대화 하나만 쓴다. 클론을 쓰지 않거나 쓸 수 없는 통화는 `cloneId`가 `null`인 대화를 쓴다.
- 그 대화의 최근 메시지 20개에서, 같은 상대가 답한 **사용자 질문만** 오래된 것부터 넣는다.
- AI 답변은 넣지 않는다. 저장된 메시지로는 사용자 지정 페르소나나 삭제된 클론이 한 답변을 구분할 수 없다.
- 대화가 없거나 조회가 실패하면 `history`는 빈 배열이고 통화는 그대로 시작한다.
- 통화 내용과 요약은 저장하지 않는다.
