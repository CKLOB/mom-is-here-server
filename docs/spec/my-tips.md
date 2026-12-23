# 내가 쓴 팁 목록 조회 · 수정 · 삭제와 검토 명세

서버와 앱이 맞춰야 하는 내가 쓴 팁 조회·수정·삭제, 자동 판정, 신고 처리 규칙과 API 계약이다 (이슈 #127, #208, #222).

## 1. 규칙

- **포함 상태**: 로그인한 회원 본인이 작성한 팁을 검토 상태(`PENDING`, `PUBLISHED`, `HIDDEN`)와 관계없이 모두 최신순(`id DESC`)으로 돌려준다.
- **숨김 사유(`hiddenReason`)**: AI가 거절하며 준 글쓴이용 문장이나, 운영자가 `PATCH /v1/admin/tips/{tipId}/review`에서 `status = HIDDEN`으로 변경할 때 함께 전달한 사유를 저장한다(최대 500자, 앞뒤 공백 정리, 빈 문자열이면 `null`). 상태가 `PENDING`이나 `PUBLISHED`로 바뀌면 `hiddenReason`은 `null`로 비워진다.
- **저장 횟수(`savedCount`)**: 작성자 본인을 제외한 다른 회원이 해당 팁을 저장(`tip_save`)한 횟수다.
- **접근 제어**: 내가 쓴 팁 목록과 수정, 삭제는 본인 소유 팁만 대상으로 한다. 타인 소유이거나 존재하지 않는 팁을 수정하거나 삭제하려 하면 존재 여부를 드러내지 않도록 `404 Not Found`로 응답한다.

### 자동 판정

- 팁을 쓰거나 고치면 응답은 바로 `PENDING`이다. 스케줄러(10초마다)가 AI 서비스 `POST /v1/tips/moderation`으로 판정을 요청한다.
- `APPROVE`면 `PUBLISHED`가 된다. 사실을 확인한 것은 아니므로 `unverified`는 `true`로 남는다. `REJECT`면 `HIDDEN`이 되고 AI가 준 문장이 `hiddenReason`이 된다.
- 운영자가 숨긴 팁, `UNSURE`나 거듭된 실패로 운영자에게 넘어간 팁, AI가 3번 거절한 팁은 고쳐도 자동 판정을 하지 않는다. `PENDING`으로 운영자를 기다린다. 운영자가 게시하면 풀린다.
- 최근 7일 동안 AI가 5번 이상 거절한 회원의 새 글과 고친 글도 판정하지 않고 운영자를 기다린다. 거절 기록(`tip_rejection`)은 회원과 시각만 담으며, 팁을 지워도 남고 탈퇴하면 지워진다. 운영자가 숨겼거나 운영자를 기다리던 팁을 지워도 한 번으로 센다.
- `HIDDEN`인데 AI가 숨긴 기록(`hidden_by_ai`)이 없으면 운영자가 숨긴 것으로 본다. 운영자가 DB에서 직접 숨길 때는 `review_status = 'HIDDEN'`과 함께 `hidden_by_ai = FALSE`로 바꾼다.
- `UNSURE`면 `PENDING`으로 남고 다시 판정하지 않는다. AI 호출이 실패해도 `PENDING`이며, 간격을 최대 1시간까지 늘려 다시 요청하다가 약 이틀 동안 계속 실패하면 그만둔다. AI의 하루 사용량이 소진돼도 풀린 뒤 판정한다. 남은 팁은 운영자가 검토한다.
- 판정하는 사이 글을 고쳤거나 운영자가 먼저 상태를 바꿨으면 그 판정은 버린다.
- 자동 판정이나 운영자 검토 API로 게시되거나 숨겨지면 글쓴이에게 알림(`kind = AI`, `deepLink = /knowhow/mine`)을 보낸다.
- `TIP_AUTO_REVIEW_ENABLED=false`면 판정하지 않고 모두 `PENDING`으로 둔다. 다시 켜면 그동안 쌓인 팁부터 판정한다.

### 신고

- 글쓴이가 아닌 회원의 신고가 3건 쌓일 때마다(3, 6, 9건) 처리한다. 한 회원은 같은 팁을 한 번만 신고할 수 있다.
- AI가 게시한 팁은 게시한 채로 다시 판정한다. `REJECT`일 때만 숨기고 글쓴이에게 알린다. 통과하거나, 애매하거나, AI 호출이 실패하거나, 자동 판정이 꺼져 있으면 게시를 유지한다. 몇 명이 짜고 신고해도 신고 수만으로는 내려가지 않는다.
- 운영자가 게시한 팁은 다시 판정하지 않는다.
- 두 경우 모두 경고 로그를 남기고 `TIP_OPERATOR_MEMBER_IDS`에 적은 회원에게 알림을 보낸다.

## 2. API

모든 엔드포인트는 인증(`Authorization: Bearer <accessToken>`)이 필요하다. 오류 응답 형식은 `{ "status": 404, "message": "..." }`이다.

### 2-1. 내가 쓴 팁 목록 조회

`GET /v1/tips/mine?page={page}&size={size}`

| 쿼리 파라미터 | 필수 | 기본값 | 설명 |
| --- | --- | --- | --- |
| `page` | | `0` | 0부터 시작하는 페이지 번호. `0` 미만이면 `400 Bad Request`. |
| `size` | | `20` | 페이지 크기. `1` ~ `100`. 범위를 벗어나면 `400 Bad Request`. |

응답 `200 OK`

```json
{
  "content": [
    {
      "id": 42,
      "memberId": 1,
      "title": "흰옷 얼룩 제거",
      "body": "과탄산소다를 따뜻한 물에 풀어 30분 담가 두세요.",
      "source": "살림 백과",
      "reviewStatus": "PUBLISHED",
      "unverified": false,
      "hiddenReason": null,
      "savedCount": 12,
      "createdAt": "2026-12-20T09:00:00"
    },
    {
      "id": 41,
      "memberId": 1,
      "title": "광고성 글",
      "body": "특정 상품 홍보 내용",
      "source": null,
      "reviewStatus": "HIDDEN",
      "unverified": true,
      "hiddenReason": "홍보성 내용이 포함되어 숨김 처리되었습니다.",
      "savedCount": 0,
      "createdAt": "2026-12-19T18:30:00"
    }
  ],
  "page": {
    "size": 20,
    "number": 0,
    "totalElements": 2,
    "totalPages": 1
  }
}
```

### 2-2. 내가 쓴 팁 삭제

`DELETE /v1/tips/{tipId}`

- 본인이 작성한 팁을 검토 상태(`PENDING`, `PUBLISHED`, `HIDDEN`)와 무관하게 삭제한다.
- 해당 팁에 연결된 저장(`tip_save`)·신고(`tip_report`) 기록도 함께 삭제된다.
- 본인 소유가 아니거나 존재하지 않는 `tipId`면 `404 Not Found`를 반환한다.

응답 `204 No Content`

### 2-3. 내가 쓴 팁 수정

`PUT /v1/tips/{tipId}`

요청 본문은 팁 게시(`POST /v1/tips`)와 같다. 보낸 값으로 모두 바꾸므로 `source`를 생략하면 출처가 지워진다.

```json
{
  "title": "흰옷 얼룩 제거",
  "body": "과탄산소다를 40도 물에 풀어 30분 담가 두세요.",
  "source": "살림 백과"
}
```

- 어떤 상태의 팁이든 고칠 수 있다. 내용이 바뀌면 `PENDING`, `unverified = true`, `hiddenReason = null`이 되고 다시 검토받는다. 게시된 팁도 통과할 때까지 공개되지 않는다.
- 앞뒤 공백을 뺀 내용이 그대로면 상태를 바꾸지 않는다. 숨긴 글을 그대로 다시 보내면 숨긴 상태로 남는다.
- 제목, 본문, 출처에 전화번호나 이메일이 있으면 `400 Bad Request`, 본인 소유가 아니거나 존재하지 않으면 `404 Not Found`다.

응답 `200 OK` (`TipResDto`)

### 2-4. 운영자 팁 검토 (숨김 사유 추가)

`PATCH /v1/admin/tips/{tipId}/review`

요청 본문

```json
{
  "status": "HIDDEN",
  "unverified": null,
  "hiddenReason": "홍보성 내용이 포함되어 숨김 처리되었습니다."
}
```

- `hiddenReason`: 선택, 최대 500자. `status`가 `HIDDEN`일 때만 저장되며, 다른 상태에서는 `null`로 초기화된다.
- 응답 `TipResDto`에도 `hiddenReason` 필드가 포함된다.
