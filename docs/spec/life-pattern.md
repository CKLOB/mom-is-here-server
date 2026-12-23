# 생활 패턴 분석 명세

루틴·일정·구매 기록을 함께 보는 분석과 제안(이슈 #215)의 규칙과 API 계약이다. 요일·시간대, 이번 주 요약, 자주 미루는 일, 바쁜 날, 다시 살 때를 다룬다.

- 모든 API는 인증(`Authorization: Bearer <accessToken>`)이 필요하고 본인 기록만 쓴다. 가족에게 공유하지 않는다.
- 서버 규칙으로 조회할 때 계산하고 LLM은 쓰지 않는다([ADR 0015](../adr/0015-server-ai-role-split.md)). 문구는 회원 언어(ko·en·ja) 템플릿이다.
- AI 대화 내용과 일정 제목은 읽지 않는다. 일정은 시작 시각과 개수만 쓴다.
- [한 번만 할 일](routine.md)은 이번 주 요약의 횟수에만 센다. `routines`, 요일·시간대, 자주 미루는 일, 모든 제안에는 넣지 않는다.
- 새 알림은 보내지 않는다. 날짜와 시간대는 서버 시간대 기준이다.

## 1. 조회

`GET /v1/life-patterns`

```json
{
  "enabled": true,
  "calendarIntegrated": true,
  "weekly": {
    "status": "READY",
    "count": 5,
    "lastWeekCount": 3,
    "routines": [{ "name": "빨래", "count": 3 }, { "name": "청소", "count": 2 }],
    "message": "이번 주에 집안일을 5번 했어요. 지난주 이맘때보다 2번 많아요."
  },
  "routines": [
    {
      "routineId": 3,
      "name": "빨래",
      "habit": {
        "status": "READY",
        "recordCount": 6,
        "requiredCount": 4,
        "weekday": "SATURDAY",
        "timeOfDay": "MORNING",
        "matchCount": 5,
        "message": "빨래, 주로 토요일 오전에 해요."
      },
      "postponement": {
        "status": "NO_CLEAR_PATTERN",
        "postponeCount": 1,
        "completionCount": 6,
        "requiredCount": 3,
        "message": null
      }
    }
  ],
  "busyDay": { "date": "2026-12-24", "eventCount": 4, "busy": true },
  "suggestion": {
    "type": "BUSY_DAY",
    "routineId": 3,
    "routineName": "빨래",
    "message": "내일 일정이 4개예요. 빨래, 오늘 할까요?",
    "reason": "내일 캘린더 일정 4개 기준이에요.",
    "recordCount": 4,
    "currentCycleDays": null,
    "suggestedCycleDays": null,
    "purchaseId": null,
    "itemName": null
  }
}
```

| `status` | 뜻 |
| --- | --- |
| `READY` | 결과가 있다 |
| `NOT_ENOUGH_RECORDS` | 기록이 모자라 판단하지 않았다. `recordCount`와 `requiredCount`로 얼마나 더 필요한지 안내한다 |
| `NO_CLEAR_PATTERN` | 기록은 충분하지만 뚜렷한 패턴이 없다 |

### 이번 주 요약

- 월요일 0시부터 지금까지 완료한 횟수다. `lastWeekCount`는 지난주 월요일부터 같은 요일·시각까지다.
- 지난주보다 많을 때만 문구에서 견준다. 적으면 한 일만 말한다.
- 이번 주 완료가 없으면 `NOT_ENOUGH_RECORDS`다.

### 요일·시간대(`habit`)

- 최근 완료 12개를 보고, 같은 날 완료는 한 번으로 센다. 4번 이상이어야 판단한다.
- 같은 요일·시간대에 60% 이상 몰리면 둘 다, 아니면 60% 이상인 요일, 그다음 시간대 하나만 알려준다. 나머지는 `null`이다.
- `timeOfDay`는 `DAWN`(0~6시), `MORNING`(6~12시), `AFTERNOON`(12~18시), `EVENING`(18~24시)이다.

요일·시간대와 이번 주 요약에서는 루틴을 만들 때 적은 '마지막으로 한 날'을 뺀다. 앱이 만든 직후 완료로 보내므로, 완료 시각이 루틴을 만든 시각에서 15초 안이거나 그보다 앞서면 '마지막으로 한 날'로 본다.

### 자주 미루는 일(`postponement`)

- 미루기 API를 부를 때마다 시각과 일수를 남긴다. 이 기록은 V58을 배포한 뒤부터 쌓인다.
- 최근 90일의 미룬 날과 완료한 날을 센다. 같은 날 여러 번은 한 번이다. 완료 기록은 최근 12개까지만 견준다.
- 미룬 날이 3번 이상이고 완료한 날보다 적지 않으면 `READY`(자주 미루는 일)다.
- 회원이 주기를 정하거나 주기 제안에 답하면 그 뒤 기록부터 다시 센다.

### 바쁜 날(`busyDay`)

- 캘린더 연동과 `CALENDAR_INTEGRATION` 동의가 모두 있어야 분석한다. 하나라도 없으면 `calendarIntegrated`는 `false`, `busyDay`는 `null`이다.
- 내일 시작하는 일정이 3개 이상이면 `busy`다. 0시에 시작하는 일정은 종일 일정으로 보고 세지 않는다.

## 2. 제안

`suggestion`의 필드는 `type`에 따라 다르다. 해당하지 않으면 `null`이다.

| 필드 | `BUSY_DAY` | `CYCLE`·`POSTPONE` | `REPURCHASE` |
| --- | --- | --- | --- |
| `routineId`, `routineName` | 있음 | 있음 | `null` |
| `currentCycleDays`, `suggestedCycleDays` | `null` | 있음 | `null` |
| `purchaseId`, `itemName` | `null` | `null` | 있음 |
| `recordCount` | 내일 일정 수 | 완료 횟수 · 미룬 날 수 | 산 날 수 |

`type`, `message`, `reason`, `recordCount`는 항상 있다. 앱은 `type`을 먼저 보고, 모르는 `type`이면 제안을 보여 주지 않는다.

`suggestion`은 한 번에 하나다. 아래 순서로 먼저 나온 것 하나만 내려준다. 회원이 수락하기 전에는 아무것도 바꾸지 않는다.

| 순서 | `type` | 조건 | 수락 | 거절 |
| --- | --- | --- | --- | --- |
| 1 | `BUSY_DAY` | 내일이 바쁘고 오늘 일정이 내일보다 적으며, 예정일이 내일인 루틴이 있다 | `POST /v1/life-patterns/busy-day/accept` | `POST /v1/life-patterns/busy-day/reject` |
| 2 | `CYCLE` | 루틴 응답의 `cycleSuggestion`과 같다. 여럿이면 근거 간격이 많은 것 | `POST /v1/routines/{id}/cycle-suggestion/accept` | `POST /v1/routines/{id}/cycle-suggestion/reject` |
| 3 | `POSTPONE` | 자주 미루는 일이고 `CYCLE` 제안이 없다. 여럿이면 미룬 날이 많은 것 | 〃 | 〃 |
| 4 | `REPURCHASE` | 구매 간격으로 보아 다시 살 때가 된 물품이 있다. 여럿이면 산 날이 많은 것, 같으면 산 지 오래된 것 | `POST /v1/life-patterns/repurchase/accept` | `POST /v1/life-patterns/repurchase/reject` |

- `BUSY_DAY`는 분리수거, 요일 반복, 매일 하는 루틴, 오늘 이미 한 루틴에는 제안하지 않는다.
- `POSTPONE`은 분리수거와 요일 반복에는 제안하지 않는다. 제안하는 주기는 `지금 주기 + 한 번 완료할 때까지 미룬 일수의 중앙값`이고, 1일 이상 늘리되 지금 주기의 두 배를 넘지 않는다.
- `CYCLE`과 `POSTPONE`을 수락할 때는 `{ "cycleDays": suggestedCycleDays }`를 보낸다. 규칙은 [루틴 명세](routine.md) 4절과 같다.

### 바쁜 날 수락·거절

- 수락: `{ "routineId": 3 }`. 그 루틴의 예정일을 하루 앞당긴다. 제안이 바뀌었거나 없으면 `409`다.
- 거절: 본문 없음. 예정일은 그대로다. 제안이 없으면 아무것도 바꾸지 않는다.
- 둘 다 답한 뒤의 분석(1절 응답)을 돌려주고, 그날은 `BUSY_DAY`를 다시 제안하지 않는다. 오늘 이미 답했으면 다시 보내도 바뀌지 않는다.

### 다시 살 때(`REPURCHASE`)

```json
{
  "type": "REPURCHASE",
  "routineId": null,
  "routineName": null,
  "message": "휴지, 산 지 30일 됐어요. 장보기에 넣을까요?",
  "reason": "최근 구매 5번 기준이에요. 보통 28일마다 샀어요.",
  "recordCount": 5,
  "currentCycleDays": null,
  "suggestedCycleDays": null,
  "purchaseId": 7,
  "itemName": "휴지"
}
```

- 최근 1년의 [구매 기록](pantry.md)에서 이름이 같은(앞뒤 공백·대소문자 무시) 물품을 묶는다. "휴지"와 "휴지 30롤"은 다른 물품이다.
- 간격은 루틴의 실제 주기와 같은 규칙으로 계산한다. 같은 날 산 것은 한 번으로 세고, 최근 간격 5개까지의 중앙값을 쓴다. 산 날이 4번보다 적거나 간격이 고르지 않으면 제안하지 않는다.
- 마지막으로 산 지 그 간격 이상 지났을 때 제안한다. 간격의 3배가 넘으면 이제 그 간격으로 사지 않는 것으로 보고 제안하지 않는다.
- 장보기 목록에 아직 사지 않은 항목으로 있거나 보유 물품에 있으면 제안하지 않는다.
- 수락과 거절 모두 `{ "purchaseId": 7 }`을 보내고, 답한 뒤의 분석(1절 응답)을 받는다. `purchaseId`가 없으면 `400`이다.
- 수락: 이름과 분류를 그대로 장보기 목록에 담는다. 분량은 비워 둔다. 오늘 이미 답한 제안이면 다시 보내도 바뀌지 않는다. 더는 제안할 때가 아니거나 본인 기록이 아니면 `409`다. 그 사이 앞 순서의 제안이 생겼어도 수락할 수 있다.
- 거절: 장보기 목록은 그대로다. 제안할 때가 아니면 아무것도 바꾸지 않는다.
- 답하면 그 물품은 구매 간격만큼(적어도 7일) 다시 제안하지 않는다. 새로 사면 그 구매부터 다시 센다.
- 구매 기록은 V57을 배포한 뒤부터 쌓인다.

## 3. 분석 끄기

`PUT /v1/life-patterns/setting` `{ "enabled": false }` → 1절 응답. `enabled`가 없거나 `null`이면 `400`이다. 기본은 켜짐이다.

끄면

- 조회 응답은 `enabled: false`이고 나머지는 비어 있다. 루틴 응답의 `recordedCycleDays`와 `cycleSuggestion`도 `null`이다.
- 미룬 기록을 지우고 더 남기지 않는다. 다시 켜면 그때부터 쌓는다.
- 구매 기록은 보유 물품 확인에도 쓰므로 남기고, 다시 살 때는 계산하지 않는다. 끈 동안 다시 살 때를 수락하면 `409`다.
- 완료 기록은 예정일 계산에도 쓰므로 남긴다. 일요일의 주간 알림은 알림 설정을 따르므로 이 설정과 상관없다.

탈퇴하면 완료·미룬·구매 기록과 설정을 회원과 함께 지운다. 루틴을 지우면 그 루틴의 미룬 기록도 지운다.
