# 알림 목록 · 읽음 처리 명세

서버와 앱이 맞춰야 하는 알림함 이력 보관 규칙과 API 계약이다 (이슈 #105).

## 1. 이력 저장 규칙

- 모든 알림은 발송 시점(`NotificationService.sendNagging`, `NotificationService.saveNotice`)에 `notification_history` 테이블에 저장한다.
- **알림 전체 끄기(`enabled = false`)** 인 회원에게는 푸시를 보내지 않고 이력에도 저장하지 않는다.
- **종류별 받기 설정(`careEnabled = false`, `familyEnabled = false`)** 이 꺼진 종류는 기기 푸시만 생략하고, **알림 이력에는 남긴다** (이슈 #161). `AI`, `ROUTINE`은 별도 토글을 두지 않으며, 안부 전화는 `check_in_call_setting`에서 따로 관리한다.
- **방해 금지 시간(조용한 시간) 또는 스누즈(미루기)** 중 처리는 알림에 따라 다르다 (이슈 #175).
  - `saveNotice`(가족 알림 등): 기기 푸시만 생략하고, **알림 이력에는 남긴다**.
  - `sendNagging`(잔소리): 푸시·이력·중복 방지 기록을 모두 남기지 않고 건너뛴다. 방해 금지·스누즈가 끝난 뒤 첫 매시 정각 실행에서 푸시와 이력을 함께 남긴다. 단, `careEnabled = false`인 회원은 미룰 푸시가 없으므로 바로 이력만 남긴다.
- 일정 전 알림(`saveEventReminder`)은 잔소리와 같은 중복 방지·하루 한도를 쓰고, 보내지 않는 때에는 이력도 남기지 않는다 ([일정 명세](calendar-event.md) 4절, 이슈 #225).
- 깨워줄지 묻는 제안(`saveWakeUpProposal`)도 일정 전 알림과 같다. `wakeUpProposalEnabled`를 켠 회원에게만 보낸다 ([제안 명세](wake-up-proposal.md), 이슈 #292).
- 기기 토큰이 없거나 푸시 권한이 꺼진 회원도 이력에는 남는다.
- 이력(잔소리는 중복 방지 기록 포함)을 커밋한 뒤 푸시를 보낸다. 저장이 실패하면 푸시하지 않는다. 푸시가 실패해도 이력은 남고 다시 보내지 않는다 (이슈 #188).
- 맞춤형 잔소리(`sendNagging`)의 당일 중복 방지(`dedup_key`)와 일일 한도는 이력 저장 전 단계에서 적용하므로, 같은 항목이 매시 중복 기록되지 않는다.
- 앱의 "오늘 / 어제 / 이번 주" 구간 그룹핑은 각 항목의 `createdAt`(UTC ISO-8601)을 기준으로 클라이언트가 나눈다.

## 2. 보관 기간 및 정리

- 기본 보관 기간은 **30일**이다 (`NOTIFICATION_HISTORY_RETENTION_DAYS`, 기본값 `30`).
- 매일 새벽 4시(`NotificationHistoryCleanupScheduler`)에 보관 기간이 지난 알림 이력을 일괄 삭제한다.
- 회원이 탈퇴하면 외래 키(`ON DELETE CASCADE`)로 본인 이력이 함께 삭제된다.

## 3. 공통 필드 규칙

### `kind` (알림 종류)

| 값 | 설명 |
| --- | --- |
| `CARE` | 생활 케어 잔소리 알림 (`sendNagging`), 일정 전 알림, 깨워줄지 묻는 제안 |
| `FAMILY` | 가족 질문·답변 등 가족 연결 알림 |
| `AI` | AI 엄빠 관련 알림, 공유 팁 검토 결과와 운영자용 신고(팁·소식) 알림, 말로 시킨 생활 가이드의 완료·실패 |
| `ROUTINE` | 루틴 관련 알림 |

### `deepLink` (이동 경로)

- 앱 내 상대 경로(`/`로 시작)를 내려준다. 이동 대상이 없으면 `null`이며, 클라이언트가 해석할 수 없는 경로이거나 `null`이면 홈으로 이동한다.
- 현재 서버가 채우는 경로:
  - 생활 케어 잔소리(`CARE`): `"/routines"`
  - 깨워줄지 묻는 제안(`CARE`): `"/wake-up-proposals/{proposalId}"`
  - 가족 질문 등록·답변(`FAMILY`): `"/family/questions/{questionId}"`
  - 초대 수락·거절, 연결 끊김, 새 소식(`FAMILY`): `"/family"`
  - 가족 레시피 승인 요청·승인·거절(`FAMILY`): `"/knowhow/recipes"`
  - 공유 팁 게시·숨김(`AI`): `"/knowhow/mine"`
  - 말로 시킨 생활 가이드를 다 만듦(`AI`): `"/knowhow/guides/{guideId}"`

## 4. 푸시 data

알림 이력을 저장하고 보내는 모든 푸시(`sendNagging`, `saveNotice`)는 제목·내용과 함께 아래 값을 보낸다 (이슈 #172). 앱은 이 값으로 화면을 열고 해당 알림을 읽음 처리한다.

| 키 | 필수 | 값 |
| --- | --- | --- |
| `notificationId` | O | 저장한 알림 이력의 `id`. **문자열**이다 (예: `"42"`). 읽음 처리 API의 `{id}`에 쓴다. |
| `deepLink` | | 알림 이력의 `deepLink` (예: `"/family/questions/7"`). 이력 값이 `null`이면 키를 생략한다. |

- Android(FCM): `notification` 메시지에 `data`로 함께 보낸다.
- iOS(APNs alert): payload의 `aps` 바깥 최상위 custom key로 보낸다.

```json
{
  "aps": { "alert": { "title": "엄빠", "body": "부모님이 질문에 답했어요." }, "sound": "default" },
  "notificationId": "42",
  "deepLink": "/family/questions/7"
}
```

## 5. API

모든 엔드포인트는 인증(`Authorization: Bearer <accessToken>`)이 필요하며, 로그인한 회원 본인의 알림만 대상으로 한다. 오류 응답 형식은 `{ "status": 404, "message": "..." }`이다.

### 5-1. 알림 목록 조회

`GET /v1/notifications?cursor={id}&size={size}`

| 쿼리 파라미터 | 필수 | 기본값 | 설명 |
| --- | --- | --- | --- |
| `cursor` | | 없음 | 이전 응답의 `nextCursor` (이 ID보다 작은 최신 항목부터 조회). 1 이상. |
| `size` | | `20` | 페이지 크기. `1` ~ `100`. |

응답 `200 OK`

```json
{
  "items": [
    {
      "id": 42,
      "kind": "FAMILY",
      "title": "엄빠",
      "body": "부모님이 질문에 답했어요.",
      "deepLink": "/family/questions/7",
      "readAt": null,
      "createdAt": "2026-12-18T00:00:00Z"
    }
  ],
  "nextCursor": 23,
  "hasNext": true
}
```

- 최신순(`id DESC`)으로 정렬한다.
- 마지막 페이지이면 `hasNext`는 `false`, `nextCursor`는 `null`이다.

### 5-2. 안 읽은 알림 수 조회

`GET /v1/notifications/unread-count`

응답 `200 OK`

```json
{
  "unreadCount": 3
}
```

### 5-3. 알림 한 건 읽음 처리

`PATCH /v1/notifications/{id}/read`

- 본인 소유가 아니거나 존재하지 않는 `id`면 `404 Not Found`를 반환한다.
- 이미 읽은 알림(`readAt != null`)을 다시 호출해도 오류가 나지 않으며 기존 `readAt`을 그대로 반환한다(멱등).

응답 `200 OK`

```json
{
  "id": 42,
  "kind": "FAMILY",
  "title": "엄빠",
  "body": "부모님이 질문에 답했어요.",
  "deepLink": "/family/questions/7",
  "readAt": "2026-12-18T00:05:12Z",
  "createdAt": "2026-12-18T00:00:00Z"
}
```

### 5-4. 알림 전체 읽음 처리

`POST /v1/notifications/read-all`

- 로그인한 회원의 `readAt == null`인 알림을 모두 현재 시각으로 읽음 처리한다. 안 읽은 알림이 없어도 `200 OK`(`updatedCount: 0`)를 반환한다(멱등).

응답 `200 OK`

```json
{
  "updatedCount": 3
}
```

## 6. 알림 설정 API (종류별 받기)

이슈 #161에서 알림 종류별 받기 설정(`careEnabled`, `familyEnabled`)이 추가되었다.

### 6-1. 알림 설정 조회

`GET /v1/notifications/settings`

응답 `200 OK`

```json
{
  "enabled": true,
  "intensity": "MEDIUM",
  "quietHoursStart": "22:00:00",
  "quietHoursEnd": "07:00:00",
  "snoozeUntil": null,
  "careEnabled": true,
  "familyEnabled": true,
  "eventReminderEnabled": true,
  "wakeUpProposalEnabled": false
}
```

- 설정이 아직 없는 회원은 기본값(`enabled = true`, `intensity = MEDIUM`, `careEnabled = true`, `familyEnabled = true`, `eventReminderEnabled = true`, `wakeUpProposalEnabled = false`)으로 반환한다.

### 6-2. 알림 설정 변경

`PUT /v1/notifications/settings`

요청 본문

```json
{
  "enabled": true,
  "intensity": "MEDIUM",
  "quietHoursStart": "22:00:00",
  "quietHoursEnd": "07:00:00",
  "careEnabled": false,
  "familyEnabled": true,
  "eventReminderEnabled": true,
  "wakeUpProposalEnabled": false
}
```

| 필드 | 필수 | 설명 |
| --- | --- | --- |
| `enabled` | O | 알림 전체 켜기/끄기 |
| `intensity` | O | 잔소리 강도 (`LOW`, `MEDIUM`, `HIGH`) |
| `quietHoursStart` | | 방해 금지 시작 시각 (`HH:mm:ss`). 정하지 않았거나 `null`로 저장하면 기본값 `23:00:00`을 쓴다. |
| `quietHoursEnd` | | 방해 금지 종료 시각 (`HH:mm:ss`). 정하지 않았거나 `null`로 저장하면 기본값 `08:00:00`을 쓴다. |
| `careEnabled` | | 할 일 잔소리(`CARE`) 푸시 받기. 생략(`null`) 시 기존 값 유지 (하위 호환) |
| `familyEnabled` | | 가족 질문·답장(`FAMILY`) 푸시 받기. 생략(`null`) 시 기존 값 유지 (하위 호환) |
| `eventReminderEnabled` | | 일정 전 알림 받기. 생략(`null`) 시 기존 값 유지 (하위 호환) |
| `wakeUpProposalEnabled` | | 내일 일정에 맞춰 깨워줄지 묻는 제안 받기. 기본 `false`. 생략(`null`) 시 기존 값 유지 (하위 호환) |

응답 `200 OK` — 조회 응답과 동일한 `NotificationSettingResDto`를 반환한다.
