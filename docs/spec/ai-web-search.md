# 대화 중 웹에서 찾아 답하기 명세

채팅과 통화에서 인터넷에 있는 지금 정보를 물으면 AI 서비스가 찾아보고 답한다 (이슈 #310, [ADR 0033](../adr/0033-web-search.md)). 언제 무엇을 찾는지는 AI 서비스가 정한다.

## 찾는 조건

세 가지가 모두 맞을 때만 AI에 찾아도 된다고 알린다. 아니면 찾지 않고 평소처럼 답한다. 오류나 안내는 없다.

| 조건 | 기본값 |
| --- | --- |
| 환경변수 `AI_WEB_SEARCH_ENABLED` | `false` |
| 회원 설정 "웹에서 찾아보기" | 켜짐 |
| 하루 한도 `AI_WEB_SEARCH_DAILY_LIMIT` | 회원마다 20번 |

환경변수가 꺼져 있으면 AI 요청, 채팅 응답, 통화 티켓이 전과 같다.

## 회원 설정

인증(`Authorization: Bearer <accessToken>`)이 필요하다. 본인의 설정만 읽고 바꾼다.

`GET /v1/ai/web-search` → `200 OK`

```json
{ "enabled": true, "available": true }
```

| 필드 | 설명 |
| --- | --- |
| `enabled` | 회원의 설정. 바꾼 적이 없으면 `true` |
| `available` | 서버가 이 기능을 켰는지. `false`면 `enabled`와 관계없이 찾지 않는다. 앱은 설정을 보여 주지 않는다 |

`PUT /v1/ai/web-search` → `200 OK`. 응답은 `GET`과 같다. `enabled`가 없으면 `400`이다.

```json
{ "enabled": false }
```

- 끄면 다음 질문과 다음에 시작하는 통화부터 찾지 않는다. 이미 시작한 통화에서는 끝날 때까지 찾을 수 있다.
- 꺼도 이미 받은 답변의 출처는 남는다. 대화를 지우면 함께 지운다.
- `available`이 `false`여도 바꿀 수 있다.
- 탈퇴하면 설정과 횟수를 함께 지운다.

## 채팅

앱의 요청은 그대로다. 웹에서 찾은 출처는 답변과 메시지 목록의 `sources`에 `origin: "WEB"`으로 온다.

```json
{
  "id": 102,
  "conversationId": 12,
  "role": "ASSISTANT",
  "content": "남산서울타워는 평일에 밤 10시 30분까지 해요.",
  "sources": [
    {
      "title": "남산서울타워 운영 시간",
      "name": "",
      "url": "https://tower.example.com/hours",
      "lastVerifiedAt": null,
      "origin": "WEB"
    }
  ]
}
```

관련 필드만 적었다.

- 웹 출처는 최대 3개다. 공통 지식과 가족 출처 뒤에 온다.
- `url`은 `http`나 `https`이고 2000자를 넘지 않는다. 아니면 그 출처를 버린다. 주소 앞에 계정을 붙인 것(`https://a@b`)도 버린다. 앱은 그대로 연다.
- `title`은 한 줄로 펴고 200자에서 자른다. 제목이 없으면 사이트 이름(호스트)이다. `name`은 빈 글이다.
- 찾았지만 쓸 출처가 없으면 `sources`에 웹 출처가 없다.
- 찾을 말과 찾은 글은 저장하지 않고 로그에 남기지 않는다.

## 하루 횟수

- 한국 날짜로 센다. 한국 시각 자정에 새로 센다.
- 채팅은 AI가 실제로 찾은 답변만 한 번으로 센다. 출처가 없거나 찾기에 실패해도 센다. AI를 부르기 전에 먼저 세고, 찾지 않은 답변이면 돌려준다. 그래서 동시에 보낸 질문도 한도를 넘지 못한다.
- 답변을 받지 못하면 찾았는지 알 수 없어 센 채로 둔다.
- 통화는 `canSearch`를 넣은 통화 하나를 3번으로 센다. 찾지 않은 통화도 같다. 남은 횟수가 3번보다 적으면 그 통화에서는 찾지 않는다.

## AI 서비스와의 계약

| 자리 | 값 |
| --- | --- |
| `POST /v1/chat` 요청 | `canSearch: true`. 찾지 않을 때는 필드가 없다 |
| `POST /v1/chat`의 `done` | `searched: true`. 실제로 찾았으면 출처가 없거나 실패해도 있다. 찾지 않았으면 없다 |
| `POST /v1/chat`의 `done.sources` | 웹 출처 `{ "origin": "web", "title": "…", "url": "https://…" }`. 공통 지식(`common`), 가족(`family`), 부모 프로필(`parentProfile`)과 같은 목록에 넣는다. server는 `origin`이 없어도 웹 출처로 읽는다 |
| 통화 티켓 | 선택 클레임 `canSearch: true` |

server가 `canSearch`를 보내지 않았으면 AI가 준 웹 출처를 쓰지 않는다.
