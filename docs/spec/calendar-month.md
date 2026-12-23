# 월간 캘린더 조회 명세

서버와 앱이 맞춰야 하는 월간 달력 조회 API 계약이다. 캘린더 연동 방식의 배경은 [ADR 0004](../adr/0004-calendar-weather-integration.md)를 따른다.

## 1. 범위

- 로그인한 회원 본인의 특정 월(`year`, `month`)에 해당하는 일정과 집안일(루틴) 예정일을 날짜별로 내려준다.
- 조회 범위는 서버 현재 월 기준 전후 12개월(포함)로 제한한다.
- 일정과 집안일이 모두 없는 날짜는 응답 `days` 배열에서 생략한다.

## 2. API

모든 오류 응답 본문은 `{ "status": 400, "message": "..." }` 형식이다.

### 2-1. 월간 일정·집안일 조회

`GET /v1/calendar/month?year=2026&month=12` (인증 필요: `Authorization: Bearer <accessToken>`)

쿼리 파라미터

| 필드    | 필수 | 설명                                                |
| ------- | ---- | --------------------------------------------------- |
| `year`  | O    | 조회할 연도 (예: `2026`)                            |
| `month` | O    | 조회할 월 (`1`~`12`). 현재 월 기준 전후 12개월 이내 |

응답 `200`

```json
{
  "year": 2026,
  "month": 12,
  "calendarIntegrated": true,
  "days": [
    {
      "date": "2026-12-04",
      "events": [
        {
          "id": 10,
          "title": "치과 예약",
          "startAt": "2026-12-04T05:00:00Z",
          "endAt": "2026-12-04T06:00:00Z",
          "externalId": "device-event-10",
          "allDay": false,
          "location": null,
          "source": "DEVICE"
        }
      ],
      "chores": [
        {
          "routineId": 3,
          "title": "빨래 돌리기",
          "dueDate": "2026-12-04",
          "cycleDays": 3,
          "category": "LAUNDRY"
        }
      ]
    }
  ]
}
```

| 필드                      | 설명                                                                     |
| ------------------------- | ------------------------------------------------------------------------ |
| `year`                    | 조회한 연도                                                              |
| `month`                   | 조회한 월 (`1`~`12`)                                                     |
| `calendarIntegrated`      | 캘린더 연동 설정(`enabled`)과 `CALENDAR_INTEGRATION` 동의가 모두 켜져 있는지 여부 |
| `days`                    | 일정 또는 집안일이 하나 이상 있는 날짜 목록 (날짜 오름차순)              |
| `days[].date`             | 날짜 (`yyyy-MM-dd`)                                                      |
| `days[].events`           | 해당 날짜에 시작(`startAt`)하는 일정 목록 (`startAt` 오름차순). 지난달부터 이어지는 일정은 1일에 넣는다. 필드는 [일정 명세](calendar-event.md)를 따른다 |
| `days[].chores`           | 해당 날짜에 예정된 루틴 목록 (`routineId` 오름차순)                      |
| `days[].chores[].routineId` | 루틴 ID                                                                |
| `days[].chores[].title`   | 루틴 이름                                                                |
| `days[].chores[].dueDate` | 주기 기반 집안일 예정일 (`yyyy-MM-dd`)                                   |
| `days[].chores[].cycleDays` | 루틴의 반복 주기(일). 요일 반복이거나 한 번만 할 일이거나 미확정이면 `null` |
| `days[].chores[].category` | 루틴 분류 (`LAUNDRY`, `CLEANING`, `RECYCLING`, `OTHER`)                 |

오류

| 상태 | 언제                                                                 |
| ---- | -------------------------------------------------------------------- |
| 400  | `year` 또는 `month` 누락, 형식 오류, `month`가 `1..12` 밖, 현재 월 기준 전후 12개월 초과 |
| 401  | 인증 토큰 없음 또는 만료                                             |

## 3. 동작 규칙

### 3-1. 집안일 예정일 계산 (서버 계산)

- 서버가 각 루틴의 `pattern` 상태(`nextDueAt`, `lastCompletedAt`, `cycleDays`)를 사용해 예정일을 계산한다.
- 기준 예정일은 `nextDueAt`이며, `nextDueAt`이 없고 `lastCompletedAt`과 `cycleDays`(1 이상)가 있으면 `lastCompletedAt + cycleDays`를 기준으로 삼는다.
- 미루기(`POST /v1/routines/{id}/postpone`)가 반영된 경우에도 `nextDueAt`이 기준이므로 변경된 예정일이 그대로 반영된다.
- 요일 반복 루틴(`weekdays`, [루틴 명세](routine.md))은 기준 예정일과 그 뒤의 반복 요일을 모두 포함한다. 미룬 예정일은 반복 요일이 아니어도 넣는다.
- 그 밖의 루틴은 기준 예정일부터 `cycleDays` 간격으로 앞으로 반복해 요청한 월 안에 들어오는 모든 날짜를 포함한다. 기준 예정일 이전 날짜로는 역산하지 않는다.
- 한 번만 할 일은 예정일 하루에만 넣고, 끝내면 넣지 않는다.
- `nextDueAt`과 `cycleDays`가 모두 아직 정해지지 않은 루틴(완료 기록 부족 등)은 목록에서 제외한다.

### 3-2. 캘린더 연동 일정 및 동기화·캐시 정책

- [ADR 0004](../adr/0004-calendar-weather-integration.md)에 따라 서버는 외부 캘린더를 OAuth로 직접 조회하지 않으며, 앱이 기기 캘린더에서 읽은 일정을 `POST /v1/calendar/events`로 전달해 DB(`calendar_event`)에 저장한다.
- `POST /v1/calendar/events`에 선택 필드 `externalId`(최대 255자)를 함께 보내면 `(member_id, external_id)` 기준으로 기존 일정을 갱신(upsert)해 중복 생성을 막는다. `externalId`가 없으면 직접 적은 일정으로 매 호출마다 새로 생성한다([일정 명세](calendar-event.md)).
- 개별 일정 삭제는 `DELETE /v1/calendar/events/{id}`로 본인 일정만 삭제할 수 있으며(성공 `204`), 존재하지 않거나 다른 회원의 일정이면 `404`를 반환한다.
- 따라서 월간 조회 시 별도 외부 동기화나 서버 캐시 계층을 두지 않고 DB를 직접 조회한다. 동기화 시점은 앱이 관리한다(앱 진입·포그라운드 복귀 또는 기기 캘린더 변경 시 전달).
- 연동 설정이 꺼져 있거나 `CALENDAR_INTEGRATION` 동의가 없으면 `calendarIntegrated: false`를 반환하고 휴대폰에서 온 일정은 제외한다(직접 적은 일정과 집안일 예정일은 계속 반환한다).
- 일정은 `[해당 월 1일 00:00, 다음 월 1일 00:00)` 반열린 구간에 걸친 것을 조회하며 `startAt` 날짜에 배치한다. 지난달에 시작했으면 1일에 배치한다. 여러 날 일정도 한 달 응답에 한 번만 나오므로 이어지는 날은 앱이 펼쳐 그린다.
