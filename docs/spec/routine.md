# 집안일 루틴 명세

서버와 앱이 맞춰야 하는 루틴 반복·수정·알림·미루기(이슈 #226)와 주기 제안(이슈 #214), 한 번만 할 일(이슈 #278)의 규칙과 API 계약이다. 일정과 합친 목록, 반복에 정하는 시각과 장소(이슈 #312)는 [합친 일정 명세](schedule.md#시각을-정한-반복)에 있다. 아래 예정 시각은 시각을 정하지 않은 루틴의 것이다. 이 API는 시각과 장소를 받거나 주지 않고, 무엇을 고쳐도 지우지 않는다.

모든 API는 인증(`Authorization: Bearer <accessToken>`)이 필요하고 본인 루틴만 다룬다. 없는 루틴은 `404`, 다른 회원의 루틴은 `403`이다.

## 1. 루틴 응답

`GET /v1/routines`는 아래 객체의 배열을, 생성·수정·완료·미루기·제안 응답은 아래 객체 하나를 돌려준다.

```json
{
  "id": 3,
  "name": "빨래",
  "category": "LAUNDRY",
  "cycleDays": 7,
  "source": "OBSERVED",
  "lastCompletedAt": "2026-12-22T00:00:00Z",
  "nextDueAt": "2026-12-29T00:00:00Z",
  "createdAt": "2026-11-01T00:00:00Z",
  "weekdays": [],
  "notificationEnabled": true,
  "recordedCycleDays": 5,
  "cycleSuggestion": { "currentCycleDays": 7, "suggestedCycleDays": 5, "intervalCount": 4 },
  "oneTime": false
}
```

| 필드 | 설명 |
| --- | --- |
| `cycleDays` | 회원이 정한 주기(일). 제안을 수락한 주기도 여기에 든다. 요일 반복이거나 한 번만 할 일이면 `null` |
| `source` | 루틴은 항상 회원이 정하므로 `OBSERVED`다. 기록으로 계산한 주기는 `recordedCycleDays`로 구분한다 |
| `weekdays` | 반복 요일(`MONDAY`~`SUNDAY`, 월요일부터). 며칠마다 반복하거나 한 번만 할 일이면 빈 배열 |
| `notificationEnabled` | 이 루틴의 잔소리를 받을지 여부. 기본 `true` |
| `recordedCycleDays` | 완료 기록으로 계산한 실제 주기(일). 기록이 모자라거나 고르지 않으면 `null` |
| `cycleSuggestion` | 주기를 바꾸자는 제안. 없으면 `null` |
| `cycleSuggestion.intervalCount` | 근거로 쓴 완료 간격 수. 완료 횟수는 여기에 1을 더한 값이다 |
| `oneTime` | 반복하지 않고 한 번만 할 일이면 `true`. 이 필드가 생기기 전에 만든 루틴은 모두 `false`다 |

## 2. 반복

- 며칠마다(`cycleDays`)와 요일(`weekdays`) 중 하나만 쓴다.
- 며칠마다: 다음 예정일은 `마지막 완료 + cycleDays`다.
- 요일: 예정 시각은 그 요일 **18:00**(서버 시간대)이다. 잔소리는 이 시각부터 나간다.
  - 만들거나 요일을 바꾸면 가장 가까운 반복 요일이 예정일이다. 오늘이 반복 요일이어도 18:00이 지났거나 오늘 이미 완료했으면 다음 요일이다.
  - 완료하면 완료한 날 다음의 반복 요일로 넘어간다. 지난 완료를 나중에 적어도 오늘보다 앞선 날로 돌아가지 않는다.
  - 완료하지 않고 지나가면 예정일은 놓친 요일에 남는다.

### 생성

`POST /v1/routines`

```json
{ "name": "분리수거", "category": "RECYCLING", "weekdays": ["TUESDAY", "FRIDAY"] }
```

`initialCycleDays`(1 이상), `weekdays`(1개 이상), `dueOn`(한 번만 할 날짜, `YYYY-MM-DD`) 중 하나만 보낸다. 둘 이상이거나 하나도 없으면 `400`이다. 통화에서 찾은 할 일 등록(`POST /v1/ai-calls/{callId}/tasks`)도 같은 본문을 받는다. `weekdays`가 비었거나 `null`이 섞여 있어도 `400`이다(수정도 같다).

### 수정

`PATCH /v1/routines/{routineId}`

| 필드 | 설명 |
| --- | --- |
| `name` | 1~50자. 공백만 보낼 수 없다 |
| `cycleDays` | 1 이상. 보내면 요일 반복이 풀린다 |
| `weekdays` | 1개 이상. 보내면 `cycleDays`가 `null`이 된다 |
| `notificationEnabled` | 이 루틴의 잔소리를 켜고 끈다. 예정일·캘린더·브리핑은 그대로다 |

보낸 필드만 바꾼다. `cycleDays`와 `weekdays`를 함께 보내면 `400`이다. 반복이 지금과 같으면 미뤄 둔 예정일을 다시 계산하지 않는다.

### 한 번만 할 일

`POST /v1/routines` `{ "name": "세탁소 들르기", "category": "OTHER", "dueOn": "2026-12-24" }`

- 예정 시각은 그날 18:00(서버 시간대)이다. 잔소리는 이 시각부터 나간다. 지난 날짜를 보내면 밀린 할 일이 된다.
- 응답은 `oneTime: true`, `cycleDays: null`, `weekdays: []`다. 하기 전에는 `lastCompletedAt`도 `null`이다.
- 완료하면 `nextDueAt`이 `null`이 되고 루틴 목록, 브리핑, 아침 알림, 잔소리, 캘린더, AI가 보는 생활 정보에서 빠진다. 완료 기록은 탈퇴할 때까지 남고 주간 횟수에 센다. 여러 번 완료해도 기록은 하나다.
- 완료를 되돌리면([말로 시킨 일](ai-action.md)) 전의 예정일로 다시 나타난다.
- 미루기, 이름과 알림 수정, 삭제는 다른 루틴과 같다. 주기 제안과 [생활 패턴 분석](life-pattern.md)에는 넣지 않는다.
- 수정에서 `cycleDays`나 `weekdays`를 보내면 반복하는 루틴이 된다. `cycleDays`면 정해 둔 날짜가 첫 예정일로 남는다. 반복하는 루틴을 한 번만 할 일로 바꾸는 API는 없다.
- `oneTime`을 모르는 앱은 주기 자리에 "주기 알아가는 중"을 보여 준다. 그 앱의 수정 화면은 이름만 고쳐도 `cycleDays: 7`을 함께 보내므로 7일마다 반복하는 루틴이 된다.
- 서버는 따로 표시를 저장하지 않는다. 회원이 정했는데(`OBSERVED`) 주기와 요일이 모두 없는 것이 한 번만 할 일이다.

## 3. 미루기

`POST /v1/routines/{routineId}/postpone` `{ "days": 1 }`

- 이미 밀린 루틴은 지금부터 `days`일 뒤로 미룬다.
- 아직 예정일이 남은 루틴은 그 예정일부터 `days`일 뒤로 미룬다. 미루기로 예정일이 당겨지지 않는다.
- `days`는 1~365다. 벗어나면 `400`이다.
- 미룬 시각과 일수를 남겨 [생활 패턴 분석](life-pattern.md)에 쓴다. 분석을 끈 회원은 남기지 않는다.

## 4. 주기 제안

서버 규칙으로 계산하고 LLM은 쓰지 않는다([ADR 0015](../adr/0015-server-ai-role-split.md)). 조회할 때 계산하므로 이미 만든 루틴에도 적용된다.

### 계산 규칙

- 같은 날 완료는 한 번으로 보고, 최근 완료 간격 최대 5개의 중앙값을 실제 주기로 본다.
- 간격이 3개 이상이고, 중앙절대편차가 중앙값의 25% 이하일 때만 계산한다.
- 지금 주기와 1일 이상이면서 20% 이상 차이 날 때만 제안한다.
- 분리수거(`RECYCLING`)와 요일 반복 루틴에는 제안하지 않는다.
- 회원이 주기를 정하거나 제안에 답하면, 그 직전 완료부터 센 간격이 다시 3개 이상 쌓여야 제안한다.
- [생활 패턴 분석](life-pattern.md)을 끈 회원에게는 제안하지 않고 `recordedCycleDays`도 `null`이다.
- 자주 미루는 일의 주기 제안(`POSTPONE`)은 루틴 응답에 넣지 않고 생활 패턴 분석에서만 내려준다. 수락과 거절은 아래 API를 함께 쓴다.

### 수락

`POST /v1/routines/{routineId}/cycle-suggestion/accept` `{ "cycleDays": 5 }`

- `cycleDays`에는 회원이 본 `suggestedCycleDays`를 보낸다.
- 주기를 바꾸고 다음 예정일을 `마지막 완료 + cycleDays`로 다시 계산한다.
- 이미 그 주기면 아무것도 바꾸지 않고 `200`이다. 중복으로 보내도 안전하다.
- 지금 제안과 다르거나 제안이 없으면 `409`다. 앱은 루틴을 다시 불러온다.

### 거절

`POST /v1/routines/{routineId}/cycle-suggestion/reject` (본문 없음)

주기와 예정일은 그대로 두고 제안만 숨긴다. 제안이 없으면 아무것도 바꾸지 않고 `200`이다.
