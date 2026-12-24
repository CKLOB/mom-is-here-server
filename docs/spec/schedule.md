# 일정(할 일과 일정을 합친 API) 명세

서버와 앱이 맞춰야 하는 합친 일정의 조회·추가·수정·삭제·완료 계약이다 (이슈 #286, #309, #312). 두 테이블을 그대로 둔 이유는 [ADR 0031](../adr/0031-unified-schedule-api.md), 일정의 완료는 [ADR 0032](../adr/0032-event-completion.md)를 따른다.

모든 API는 인증(`Authorization: Bearer <accessToken>`)이 필요하고 본인 일정만 다룬다. 토큰이 없으면 `401`이다. 오류 응답 본문은 `{ "status": 400, "message": "..." }` 형식이다. 날짜는 모두 한국 시간이고 하루는 0시에 시작한다.

예전 API(`/v1/routines`, `/v1/calendar/events`, `/v1/calendar/month`)는 그대로다. 같은 데이터를 읽고 쓰므로 함께 써도 된다.

## 1. 일정 하나

| `kind` | 저장된 곳 | `id` | 완료 | 미루기 | 규칙 |
| --- | --- | --- | --- | --- | --- |
| `EVENT` | 캘린더 일정 | 일정 ID | [`/v1/schedules/EVENT/{id}/complete`](#6-일정event-완료) | 없다. 수정으로 날짜를 옮긴다 | [일정 명세](calendar-event.md) |
| `REPEAT` | 루틴 | 루틴 ID | `/v1/routines/{id}/complete` | `/v1/routines/{id}/postpone` | [루틴 명세](routine.md) |

**`id`는 `kind`가 다르면 겹친다.** 목록의 키는 `kind`, `id`, `date`를 함께 쓴다. 반복은 날짜마다 한 항목씩 나온다.

```json
{
  "id": 1,
  "kind": "EVENT",
  "title": "치과",
  "date": "2026-12-24",
  "startAt": "2026-12-24T05:00:00Z",
  "endAt": "2026-12-24T06:00:00Z",
  "allDay": false,
  "location": "강남역",
  "repeat": "NONE",
  "cycleDays": null,
  "weekdays": null,
  "category": null,
  "completedToday": null,
  "completedAt": null,
  "overdue": false,
  "externalId": null,
  "repeatTime": null
}
```

| 필드 | 설명 |
| --- | --- |
| `date` | 이 항목을 놓을 날짜 |
| `startAt`, `endAt` | `EVENT`의 시각. 종일 일정도 값이 있다(첫날 0시, 마지막 날 **다음 날** 0시). `REPEAT`는 늘 `null`이고 시각은 `repeatTime`에 있다 |
| `repeatTime` | `REPEAT`의 예정 시각(`HH:mm`, 한국 시각). 정하지 않았으면 `null`. `EVENT`는 늘 `null` |
| `allDay` | 종일 여부. `REPEAT`는 `repeatTime`이 있어도 늘 `true`다. 반복의 시각이 있는지는 `repeatTime`으로 본다 |
| `location` | 장소. 없으면 `null` |
| `repeat` | `NONE`, `CYCLE`(며칠마다), `WEEKDAYS`(요일마다) |
| `cycleDays` | `CYCLE`의 주기(일). 아니면 `null` |
| `weekdays` | `WEEKDAYS`의 요일(월요일부터). 아니면 `null` |
| `category` | `REPEAT`의 분류(`LAUNDRY`, `CLEANING`, `RECYCLING`, `OTHER`). `EVENT`는 `null` |
| `completedToday` | `date`가 오늘이고 오늘 완료했으면 `true`. 다른 날짜의 항목은 `false`. `REPEAT`에만 있고 `EVENT`는 늘 `null` |
| `completedAt` | `EVENT`를 완료한 시각. 완료하지 않았으면 `null`. `REPEAT`는 늘 `null` |
| `overdue` | 예정일이 지나서 오늘로 옮겨 놓은 `REPEAT`면 `true` |
| `externalId` | 휴대폰 캘린더 일정의 식별자. 있으면 수정 버튼과 삭제 버튼을 보여 주지 않는다. 완료 버튼은 보여 준다 |

`kind`가 `REPEAT`인데 `repeat`가 `NONE`이면 예전 API나 AI가 만든 **한 번만 할 일**(`oneTime`)이다. 완료하고 미룰 수 있다. 새 API로는 만들지 않는다.

## 2. 목록 조회

`GET /v1/schedules?from=2026-12-24&to=2026-12-31` → `200`

```json
{
  "calendarIntegrated": false,
  "schedules": [
    {
      "id": 1, "kind": "REPEAT", "title": "분리수거", "date": "2026-12-24",
      "startAt": null, "endAt": null, "allDay": true, "location": "1층 수거장",
      "repeat": "WEEKDAYS", "cycleDays": null, "weekdays": ["TUESDAY", "THURSDAY"],
      "category": "RECYCLING", "completedToday": false, "completedAt": null, "overdue": false, "externalId": null, "repeatTime": "20:00"
    },
    {
      "id": 1, "kind": "EVENT", "title": "치과", "date": "2026-12-24",
      "startAt": "2026-12-24T05:00:00Z", "endAt": "2026-12-24T06:00:00Z", "allDay": false, "location": "강남역",
      "repeat": "NONE", "cycleDays": null, "weekdays": null,
      "category": null, "completedToday": null, "completedAt": "2026-12-24T06:10:00Z", "overdue": false, "externalId": null, "repeatTime": null
    }
  ]
}
```

### 기간

- `from`과 `to`를 모두 포함한다. 하루만 볼 때는 같은 날짜를 보낸다.
- 한 번에 62일까지다. 어느 두 달이든 들어간다.
- 두 날짜 모두 이번 달 앞뒤 12개월 안이어야 한다. 반복도 여기까지만 펼친다. 월간 조회와 같은 범위다.
- 순서는 날짜순이다. 같은 날이면 종일과 시각이 없는 반복이 먼저고, 그다음은 일정의 `startAt`과 반복의 `repeatTime`을 섞은 시각순이다.

### 일정(`EVENT`)

- 기간에 조금이라도 걸친 일정을 넣는다. 0시에 끝나는 일정은 그날에 넣지 않는다.
- 여러 날 일정도 **한 번만** 나온다. `date`는 시작한 날이고, 기간보다 먼저 시작했으면 `from`이다. 이어지는 날은 앱이 `startAt`과 `endAt`으로 펼쳐 그린다.
- 완료한 일정도 제자리에 `completedAt`과 함께 나온다.
- 직접 적은 일정은 늘 나온다. 휴대폰 일정은 연동과 `CALENDAR_INTEGRATION` 동의가 모두 있을 때만 나온다. 둘 중 하나라도 없으면 `calendarIntegrated`가 `false`다.

### 반복(`REPEAT`)

- 다음 예정일부터 앞으로만 펼친다. 며칠마다면 그 간격으로, 요일이면 그 요일마다 넣는다. 미룬 예정일은 반복 요일이 아니어도 넣는다.
- 밀린 것은 **오늘**에 넣고 `overdue`가 `true`다. 그 뒤 날짜도 오늘부터 센다. 7일마다 하는 일이 12월 20일에서 밀렸고 오늘이 24일이면 24일과 31일에 나온다. 완료와 미루기도 밀린 일을 지금부터 세기 때문이다.
  - `/v1/calendar/month`는 지금처럼 밀린 날(20일)과 27일에 넣는다. 두 응답을 한 화면에 섞지 않는다.
- 오늘 완료하면 오늘에 `completedToday: true`로 남고 다음 날짜가 따로 나온다. 앞당겨 완료한 날도 같다.
- 만든 지 15초 안에 보낸 완료는 '마지막으로 한 날'로 보므로 오늘 완료로 세지 않는다. 앱이 지금 쓰는 기준과 같다.
- 지난 날짜에는 반복이 나오지 않는다. 완료 기록은 이 목록에 없다.
- 한 번만 할 일은 하루에만 나온다. 밀렸으면 오늘 나오고, 완료하면 목록에서 빠진다.

### 오류

| 상태 | 언제 |
| --- | --- |
| 400 | `from`이나 `to`가 없음, 날짜 형식 오류, `to`가 `from`보다 앞섬, 62일이나 12개월을 넘음 |

## 3. 추가

`POST /v1/schedules` → `201`. 캘린더를 연동하지 않아도 된다.

```json
{ "title": "치과", "repeat": "NONE", "startAt": "2026-12-24T05:00:00Z", "endAt": "2026-12-24T06:00:00Z", "location": "강남역" }
```

```json
{ "title": "제주 여행", "repeat": "NONE", "startAt": "2026-12-24T15:00:00Z", "endAt": "2026-12-27T15:00:00Z", "allDay": true }
```

```json
{ "title": "빨래", "repeat": "CYCLE", "cycleDays": 3, "category": "LAUNDRY" }
```

```json
{ "title": "분리수거", "repeat": "WEEKDAYS", "weekdays": ["TUESDAY", "THURSDAY"], "category": "RECYCLING", "repeatTime": "20:00", "location": "1층 수거장" }
```

| 필드 | `NONE` | `CYCLE`, `WEEKDAYS` |
| --- | --- | --- |
| `title` | 필수, 1~100자 | 필수, 1~50자 |
| `repeat` | 필수 | 필수 |
| `startAt`, `endAt` | 필수. `endAt`이 `startAt`보다 앞서면 `400` | 보내면 `400`. 시각은 `repeatTime`으로 보낸다 |
| `repeatTime` | 보내면 `400` | 선택. `HH:mm`(한국 시각), `00:00`~`23:59` |
| `allDay` | 기본 `false` | 값을 보지 않는다 |
| `location` | 선택, 100자 이하 | 선택, 100자 이하 |
| `cycleDays` | 보내면 `400` | `CYCLE`이면 필수, 1 이상 |
| `weekdays` | 보내면 `400` | `WEEKDAYS`면 필수, 1개 이상 |
| `category` | 값을 보지 않는다 | 기본 `OTHER`. 분리수거는 `RECYCLING`으로 보내야 주기를 바꾸자고 제안하지 않는다 |
| `externalId` | 휴대폰 일정이면 꼭 보낸다. 연동이나 동의가 없으면 `403`이고, 같은 식별자가 있으면 갱신한다 | 보내면 `400` |

- 응답은 일정 하나다. `REPEAT`의 `date`는 다음 예정일이다. `CYCLE`은 오늘부터 `cycleDays`일 뒤가 첫 예정일이다.
- `repeatTime`이 있는 `WEEKDAYS`는 오늘이 그 요일이고 그 시각이 남았으면 오늘이 첫 예정일이다. 시각이 없으면 18:00으로 본다.
- '마지막으로 한 날'은 지금처럼 만든 직후 `POST /v1/routines/{id}/complete`에 `completedAt`으로 보낸다.

반복을 추가한 응답의 예다.

```json
{
  "id": 1, "kind": "REPEAT", "title": "분리수거", "date": "2026-12-24",
  "startAt": null, "endAt": null, "allDay": true, "location": "1층 수거장",
  "repeat": "WEEKDAYS", "cycleDays": null, "weekdays": ["TUESDAY", "THURSDAY"],
  "category": "RECYCLING", "completedToday": false, "completedAt": null, "overdue": false, "externalId": null, "repeatTime": "20:00"
}
```

```json
{ "status": 400, "message": "이 일정에는 startAt, endAt, externalId를 보낼 수 없습니다. 반복하는 시각은 repeatTime으로 보내 주세요." }
```

```json
{ "status": 400, "message": "repeatTime은 반복하는 일정에만 보낼 수 있습니다." }
```

`"8시"`, `"8:00"`, `"24:00"`, `"20:00:30"`처럼 형식이 틀린 `repeatTime`도 `400`이다(`"요청 본문의 형식이 올바르지 않습니다."`).

## 4. 수정

`PUT /v1/schedules/{kind}/{id}` → `200`

본문과 규칙은 추가와 같다. 보낸 값으로 모두 바꾼다. `location`이나 `repeatTime`을 빼면 지운다. **반복을 고칠 때는 이름만 바꿔도 지금의 `repeatTime`과 `location`을 함께 보낸다.** `category`와 `externalId`는 보지 않는다(반복에 `externalId`를 보내면 `400`).

- **반복 여부는 바꿀 수 없다.** `EVENT`에 `CYCLE`이나 `WEEKDAYS`를, 반복하는 `REPEAT`에 `NONE`을 보내면 `400`이다. 지우고 새로 만든다.
- `CYCLE`과 `WEEKDAYS`는 서로 바꿀 수 있다. 바꾸면 다음 예정일을 다시 계산한다. 반복이 그대로면 미뤄 둔 예정일을 지킨다.
- `repeatTime`만 바꾸면 다음 예정일의 날짜는 그대로고 시각만 바뀐다. 오늘 할 일을 이미 지난 시각으로 바꿔도 오늘에 남는다.
- 한 번만 할 일은 `{ "title": "...", "repeat": "NONE" }`으로 이름만 고친다. `repeatTime`이나 `location`을 보내면 `400`이다. 날짜는 미루기로 옮긴다.
- `REPEAT`의 응답은 다음 예정일의 항목 하나다. 화면은 목록을 다시 불러와 그린다.
- 완료한 `EVENT`의 날짜를 뒤로 옮기면 완료가 지워질 수 있다([규칙](#날짜를-옮겼을-때)).

```json
{ "status": 400, "message": "반복 여부는 바꿀 수 없습니다. 지우고 새로 만들어 주세요." }
```

| 상태 | 언제 |
| --- | --- |
| 400 | 형식 오류, `repeat`와 맞지 않는 값, 반복 여부를 바꿈, 모르는 `kind` |
| 404 | 없거나 다른 회원의 일정, 이미 끝낸 한 번만 할 일 |
| 409 | 휴대폰에서 온 일정(`"휴대폰에서 온 일정은 휴대폰 캘린더에서 고쳐 주세요."`) |

## 5. 삭제

`DELETE /v1/schedules/{kind}/{id}` → `204`

- 없거나 다른 회원의 일정이면 `404`다.
- `REPEAT`는 모든 날짜에서 지운다. 하루만 지우는 API는 없다.
- 휴대폰 일정도 지금처럼 지워지지만 다음 동기화에 다시 생긴다. 앱의 동기화가 휴대폰에서 없어진 일정을 지울 때 쓴다.

## 6. 일정(`EVENT`) 완료

| 할 일 | API | 다시 부르면 |
| --- | --- | --- |
| 완료 | `POST /v1/schedules/EVENT/{id}/complete` → `200` | 처음 완료한 시각 그대로 돌려준다 |
| 완료 취소 | `DELETE /v1/schedules/EVENT/{id}/complete` → `200` | 완료하지 않은 일정을 돌려준다 |

본문은 없다. 완료한 시각은 서버의 지금 시각이다. 응답은 일정 하나다.

```http
POST /v1/schedules/EVENT/1/complete
Authorization: Bearer <accessToken>
```

```json
{
  "id": 1, "kind": "EVENT", "title": "치과", "date": "2026-12-24",
  "startAt": "2026-12-24T05:00:00Z", "endAt": "2026-12-24T06:00:00Z", "allDay": false, "location": "강남역",
  "repeat": "NONE", "cycleDays": null, "weekdays": null,
  "category": null, "completedToday": null, "completedAt": "2026-12-24T06:10:00Z", "overdue": false, "externalId": null, "repeatTime": null
}
```

취소의 응답은 `completedAt`만 `null`이다.

- 지난 일정과 앞날의 일정도 완료된다. 여러 날 일정은 한 번에 완료한다.
- 휴대폰에서 온 일정(`externalId`가 있음)은 내용을 고칠 수 없지만 완료하고 취소할 수 있다.
- 예전 API(`/v1/calendar/today`, `/v1/calendar/month`, `/v1/calendar/events`)의 응답에는 완료 표시가 없다. 완료한 일정도 전처럼 나온다.

| 상태 | 언제 |
| --- | --- |
| 400 | `kind`가 `REPEAT`(`"반복하는 일정과 할 일은 /v1/routines로 완료해 주세요."`), 모르는 `kind` |
| 401 | 토큰이 없거나 틀림 |
| 404 | 없거나 다른 회원의 일정, 연동을 끄거나 동의를 철회해 목록에 없는 휴대폰 일정(`"일정을 찾을 수 없습니다."`) |

```json
{ "status": 404, "message": "일정을 찾을 수 없습니다." }
```

### 날짜를 옮겼을 때

**시작 날짜가 완료한 날보다 뒤로 바뀌면 완료를 지운다.** 다시 할 일이 됐기 때문이다. 앱의 수정, 말로 한 수정, 휴대폰의 다시 동기화가 모두 같다. 날짜는 한국 시간이다.

| 12월 24일에 완료한 일정 | 완료 |
| --- | --- |
| 제목, 장소, 시각만 바꿈 | 남는다 |
| 24일 일정을 26일로 옮김 | 지운다 |
| 24일 일정을 23일로 옮김 | 남는다. 날짜를 바로잡은 것으로 본다 |
| 앞당겨 완료한 30일 일정을 그대로 다시 동기화 | 남는다 |
| 앞당겨 완료한 30일 일정을 28일로 옮김 | 지운다 |

같은 `externalId`로 다시 보내면 완료가 남는다. **지금 앱의 `externalId`는 `기기 ID@시작 시각`이다.** 휴대폰에서 시작 시각을 조금이라도 바꾸면 앱이 옛 일정을 지우고 새 일정을 넣으므로 완료가 남지 않는다. 앱이 식별자를 바꾸기 전에는 서버가 같은 일정인지 알 수 없다.

### 완료한 일정을 다루는 곳

| 곳 | 완료한 일정 |
| --- | --- |
| 일정 전 알림, 아침 알림 | 넣지 않는다. 시작하기 전에 완료를 취소하면 다시 알린다 |
| 깨워줄지 묻는 제안 | 고르지 않는다. 이미 물은 제안은 `EXPIRED`가 된다 |
| 오늘 브리핑 | 손대지 않은 항목을 지운다. 완료를 취소하면 다시 넣는다. 브리핑에서 일정 항목을 수락해도 일정은 완료되지 않는다 |
| AI 채팅과 통화의 다가오는 일정 | 넣지 않는다 |
| 질문에 맞춰 찾는 일정 | 오늘부터의 일정이면 넣지 않는다. 지난 일정은 기록이라 넣는다 |
| 생활 패턴의 바쁜 날 | 전처럼 센다 |

말로 완료하는 규칙은 [말로 시킨 일 명세](ai-action.md#일정을-다-했다고-할-때)에 있다.

## 7. 반복(`REPEAT`)의 완료, 미루기, 주기 제안, 알림

새 경로는 없다. `REPEAT`의 `id`로 [루틴 API](routine.md)를 부르고 목록을 다시 불러온다.

| 할 일 | API |
| --- | --- |
| 했어요 | `POST /v1/routines/{id}/complete` `{}` |
| 하루 미루기 | `POST /v1/routines/{id}/postpone` `{ "days": 1 }` |
| 주기 제안 보기 | `GET /v1/routines`의 `cycleSuggestion` |
| 주기 제안 수락·거절 | `POST /v1/routines/{id}/cycle-suggestion/accept`, `/reject` |
| 이 일의 잔소리 켜고 끄기 | `PATCH /v1/routines/{id}` `{ "notificationEnabled": false }` |

`EVENT`의 `id`로 이 API를 부르면 안 된다. 같은 번호의 다른 루틴이 완료될 수 있다.

### 시각을 정한 반복

| 할 때 | 다음 예정 시각 |
| --- | --- |
| 완료 | 완료한 **날짜**로 다음 날짜를 정하고 시각은 `repeatTime`이다. 3일마다 20:00인 일을 28일 23:40에 완료하면 31일 20:00이다 |
| 미루기 | 날짜만 옮긴다. 이미 밀렸으면 오늘부터 센다 |
| 주기 제안 수락, 바쁜 날 앞당기기 | 날짜만 바뀐다 |
| 예전 API(`PATCH /v1/routines/{id}`)나 말로 이름과 반복을 고침 | 시각과 장소가 남는다 |
| 말로 한 일을 되돌리기 | 시각과 장소가 그대로거나 함께 돌아온다. 그 사이 앱에서 시각이나 장소를 바꿨으면 되돌리지 않는다 |

- 할 일 알림(잔소리)은 예정 시각부터 나간다. 서버는 매시 정각에 보내므로 20:00이면 20:00에, 20:30이면 21:00에 나간다. 조용한 시간이면 그 시간이 끝난 뒤에 나가고, 하루 한도도 전과 같다. 시작하기 전에 미리 알리지 않는다.
- 예정 시각이 지나면 오늘 브리핑이 놓친 일로 본다. 목록의 `overdue`는 전처럼 날짜로만 정하므로 오늘 안에는 `false`다.
- 시각을 정하지 않은 반복은 전과 같다. 며칠마다면 마지막 완료 시각, 요일이면 18:00이 예정 시각이다. 정했던 시각을 지워도 이 규칙으로 돌아간다.
- `/v1/routines`와 `/v1/calendar/month`는 시각과 장소를 받지도 주지도 않는다. `/v1/routines`의 `nextDueAt`은 정한 시각을 따른다.
- 말로 요일, 시각, 장소를 넣고 시각을 바꾸는 규칙은 [말로 시킨 일 명세](ai-action.md#add_task의-반복)에 있다.

## 8. 연동 끄기, 동의 철회, 탈퇴

- 연동을 끄면 휴대폰에서 온 일정만 완료 표시와 함께 지운다. 다시 연동해도 완료는 돌아오지 않는다. 앱에서 만든 일정과 반복은 남는다. V67 이전에 저장해 출처를 모르는 일정은 함께 지운다([ADR 0026](../adr/0026-calendar-event-source.md)).
- 동의만 철회하면 휴대폰 일정이 목록에서 빠지고 완료와 취소도 `404`다. 연동을 끄지 않고 다시 동의하면 완료 표시도 그대로 나온다.
- 탈퇴하면 모든 일정과 반복, 완료 기록을 지운다.

## 9. 다음 단계

조회와 저장(#286), 일정의 완료(#309), 반복 일정의 시각과 장소(#312)를 마쳤다. 아래는 앞의 것이 뒤의 것을 막으므로 이 순서로 한다.

1. **앱에 일정의 완료 버튼을 넣는다.** 이것이 없으면 2번에서 저장한 일정을 화면에서 완료할 수 없다. 1.0 앱은 일정에 완료 버튼을 보여 주지 않는다.
2. **AI가 말로 넣은 할 일(#275, #276)을 일정으로 저장한다.** 지금은 반복이 없으면 `oneTime` 루틴으로 저장한다. 먼저 정할 것이 셋이다.
   - 연동하지 않은 회원이 말로 넣은 일정은 `AI_MANUAL_EVENTS_ENABLED`를 켜야 AI가 다시 찾고 완료한다(#322). 켜기 전에 옮기면 연동하지 않은 회원은 말로 완료할 수 없다.
   - 날짜만 말한 일은 종일 일정이 된다. 지난 `oneTime` 할 일은 밀린 일로 오늘에 나오고 잔소리도 가지만, 지난 일정은 그날에 남는다. 완료하지 않은 지난 일정을 오늘로 옮길지 정한다.
   - 말로 한 미루기는 이미 일정에도 된다. 앱의 "하루 미루기"를 일정에도 둘지 정한다.
3. **예전 `oneTime` 할 일.** 2번을 배포한 뒤 일정으로 옮길지, 끝날 때까지 그대로 둘지 정한다. 옮기면 완료한 시각은 `completed_at`에 넣고 미룬 기록을 어디에 둘지 정한다.
4. **브리핑, 알림, AI 문맥.** 지금은 두 모델을 따로 읽는다. 연동하지 않은 회원이 직접 적은 일정은 `AI_MANUAL_EVENTS_ENABLED`를 켜면 브리핑과 AI에 나온다([ADR 0034](../adr/0034-manual-events-for-ai.md)). 하루 알림 한도를 어떻게 나눌지 정한 뒤 합친다.
5. **예전 API 정리.** 배포된 1.0 앱이 없어진 뒤에 한다.
