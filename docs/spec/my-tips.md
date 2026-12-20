# 내가 쓴 팁 목록 조회 · 삭제 명세

서버와 앱이 맞춰야 하는 내가 쓴 팁 조회·삭제 규칙과 API 계약이다 (이슈 #127).

## 1. 규칙

- **포함 상태**: 로그인한 회원 본인이 작성한 팁을 검토 상태(`PENDING`, `PUBLISHED`, `HIDDEN`)와 관계없이 모두 최신순(`id DESC`)으로 돌려준다.
- **숨김 사유(`hiddenReason`)**: 운영자가 `PATCH /v1/admin/tips/{tipId}/review`에서 `status = HIDDEN`으로 변경할 때 함께 전달한 사유를 저장한다(최대 500자, 앞뒤 공백 정리, 빈 문자열이면 `null`). 상태가 `PENDING`이나 `PUBLISHED`로 바뀌면 `hiddenReason`은 `null`로 비워진다.
- **저장 횟수(`savedCount`)**: 작성자 본인을 제외한 다른 회원이 해당 팁을 저장(`tip_save`)한 횟수다.
- **접근 제어**: 내가 쓴 팁 목록과 삭제는 본인 소유 팁만 대상으로 한다. 타인 소유이거나 존재하지 않는 팁을 삭제하려 하면 존재 여부를 드러내지 않도록 `404 Not Found`로 응답한다.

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

### 2-3. 운영자 팁 검토 (숨김 사유 추가)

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
