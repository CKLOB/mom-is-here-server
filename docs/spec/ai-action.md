# 말로 시킨 일 명세

- 이슈: #275, #278
- 결정: [ADR 0027](../adr/0027-ai-action-execution.md)
- 채팅 연결은 #276에서 한다. 지금은 통화용 내부 API와 앱 API만 있다.

`AI_ACTIONS_ENABLED=true`일 때만 동작한다. 기본은 `false`이고, 그때 아래 API는 모두 `404`다.

## 통화용 내부 API

`POST /internal/ai-calls/{sid}/actions`

AI 서비스만 부른다. `Authorization: Bearer <AI_ACTION_TOKEN>`을 보낸다. 밖에서 온 요청은 Caddy가 `404`로 막는다.

- `sid`는 통화 티켓의 `sid`(통화 ID)다. 회원은 이 통화에서 찾는다. 요청에 회원 ID를 넣어도 쓰지 않는다.
- `requestId`는 요청마다 새로 만드는 값이다(64자 이하). **다시 보낼 때는 같은 값을 보낸다.** 이미 처리한 요청이면 실행하지 않고 처음 결과를 준다. 처리하다 멈췄으면 남은 명령만 이어서 한다. 같은 값으로 다른 명령을 보내면 실행하지 않고 처음 결과만 준다.
- `commands`는 5개까지다. 순서대로 실행한다.

```json
{
  "requestId": "0b7e4c1e-5d0f-4a55-9a49-8f0f3f3f6a11",
  "commands": [
    { "kind": "ADD_EVENT", "title": "치과", "date": "2026-12-24", "time": "15:00" },
    { "kind": "COMPLETE_TASK", "title": "빨래" },
    { "kind": "DELETE_SHOPPING", "title": "우유" }
  ]
}
```

```json
{
  "results": [
    {
      "kind": "ADD_EVENT",
      "status": "DONE",
      "text": "'치과'(12월 24일 15:00~16:00) 일정을 추가했어요.",
      "actionId": 101,
      "undoable": true,
      "candidates": []
    },
    {
      "kind": "COMPLETE_TASK",
      "status": "AMBIGUOUS",
      "text": "'빨래' 할 일이 2개 있어요. 어느 것인지 알려 주세요.",
      "actionId": null,
      "undoable": false,
      "candidates": ["이불 빨래", "수건 빨래"]
    },
    {
      "kind": "DELETE_SHOPPING",
      "status": "NEEDS_CONFIRM",
      "text": "'우유' 장보기 항목을 지울까요?",
      "actionId": 102,
      "undoable": false,
      "candidates": []
    }
  ]
}
```

`CONFIRM`, `CANCEL`, `UNDO`는 대상이 여럿이면 결과도 여럿이다. 그래서 `results`가 `commands`보다 길 수 있다.

| 상태 | 뜻 |
| --- | --- |
| `400` | `requestId`가 없거나 길다, 명령이 5개를 넘는다, JSON 형식이 틀렸다 |
| `401` | 비밀값이 없거나 틀리다, server에 `AI_ACTION_TOKEN`이 비어 있다 |
| `404` | 없거나 끝났거나 최대 통화 시간이 지난 통화다, 기능이 꺼져 있다 |

## 앱 API

로그인이 필요하고 본인 것만 된다. 없거나, 다른 회원의 것이거나, 24시간이 지났으면 `404`다. 그 밖에는 `200`과 ActionResult 하나를 주고, 했는지는 `status`로 알린다.

| API | 동작 | 다시 부르면 |
| --- | --- | --- |
| `POST /v1/ai-actions/{actionId}/undo` | 한 일을 되돌린다 | `NOT_ALLOWED` "이미 되돌린 일이에요." |
| `POST /v1/ai-actions/{actionId}/confirm` | `NEEDS_CONFIRM`인 일을 한다 | 같은 `DONE` 결과 |
| `POST /v1/ai-actions/{actionId}/cancel` | `NEEDS_CONFIRM`인 일을 하지 않는다 | `DONE` |

```json
{
  "kind": "UNDO",
  "status": "DONE",
  "text": "'우유' 장보기 항목 삭제를 되돌렸어요.",
  "actionId": 102,
  "undoable": false,
  "candidates": []
}
```

## ActionCommand

모든 값은 회원이 말한 것만 채운다. 날짜는 `YYYY-MM-DD`, 시각은 `HH:mm`이고 한국 시간이다. "내일" 같은 말은 AI가 날짜로 바꿔 보낸다.

| kind | 꼭 필요한 값 | 쓰는 값 |
| --- | --- | --- |
| `ADD_EVENT` | `title`, `date`, `time` | `endTime`. 없으면 1시간이다 |
| `UPDATE_EVENT` | `title`이나 `date`, 바꿀 값 하나 이상 | `time`(지금 시작 시각), `newTitle`, `newDate`, `newTime`, `endTime`(새 끝 시각) |
| `DELETE_EVENT` | `title`이나 `date` | `time` |
| `ADD_TASK` | `title` | `date`(할 날. 반복하면 첫 예정일), `repeatDays`(며칠마다 반복할지) |
| `COMPLETE_TASK` | `title` | `date`(예정일). 지금 한 것으로 기록한다 |
| `POSTPONE_TASK` | `title`, `newDate` | `date`(지금 예정일) |
| `DELETE_TASK` | `title` | `date`(예정일) |
| `ADD_SHOPPING` | `title` | `quantity` |
| `CHECK_SHOPPING`, `DELETE_SHOPPING` | `title` | |
| `ADD_PANTRY` | `title` | `quantity`. 같은 이름이 있으면 그 물건을 고친다 |
| `DELETE_PANTRY` | `title` | |
| `CONFIRM`, `CANCEL`, `UNDO` | | |

여러 개를 뜻하면 `all: true`를 보낸다. 그때는 `title`이 없어도 된다.

### ADD_TASK의 반복

`repeatDays`는 1 이상의 정수이고 선택 값이다. **AI 서비스(mom-is-here-ai)의 명령 계약에도 같은 이름과 형식으로 넣는다.** 다른 `kind`에서는 쓰지 않는다. 분류는 항상 `OTHER`다.

| 회원의 말 | 명령 | 결과 |
| --- | --- | --- |
| "내일 세탁소 들르기 추가해줘" | `date` | 그날 [한 번만 할 일](routine.md) |
| "택배 부치기 추가해줘" | 둘 다 없음 | 오늘 한 번만 할 일. 날짜가 없으면 브리핑과 잔소리에 나오지 않아 잊기 쉬우므로 오늘로 한다 |
| "3일마다 화분에 물 주기 추가해줘" | `repeatDays: 3` | 3일마다 반복. 첫 예정일은 3일 뒤다 |
| "금요일부터 매주 이불 빨래" | `date`, `repeatDays: 7` | 7일마다 반복. 첫 예정일은 `date`다 |

- AI는 회원이 반복한다고 말했을 때만 `repeatDays`를 보낸다. "매일"은 1, "매주"는 7이다. 짐작해서 채우지 않는다.
- `repeatDays`가 1보다 작거나 `date`가 지난 날이면 `INVALID`다. 숫자가 아니면 JSON 형식이 틀린 것이라 요청 전체가 `400`이다.
- `text`로 한 번인지 며칠마다인지 알린다.
  - `'세탁소 들르기' 할 일을 추가했어요. 한 번만 하고 예정일은 12월 24일이에요.`
  - `'이불 빨래' 할 일을 추가했어요. 7일마다 반복하고 다음 예정일은 12월 25일이에요.`

## ActionResult

| status | 뜻 | `actionId` |
| --- | --- | --- |
| `DONE` | 했다 | 있음 |
| `NEEDS_CONFIRM` | 아직 하지 않았다. 확인이 필요하다 | 있음 |
| `AMBIGUOUS` | 후보가 둘 이상이다. `candidates`에 5개까지 준다 | |
| `NOT_FOUND` | 대상이나 되돌릴 일이 없다 | |
| `INVALID` | 값이 없거나 틀리다. 모르는 `kind`도 이것이다 | |
| `NOT_ALLOWED` | 규칙 때문에 하지 않았다. 이유는 `text`에 있다 | |
| `FAILED` | 저장하지 못했다 | |

- `DONE`이 아니면 하지 않은 것이다. 받는 쪽은 모르는 `status`도 하지 않은 것으로 다룬다.
- `text`는 사실만 적은 한국어 글이다. AI는 이 글과 다르게 했다고 말하면 안 된다.
- `undoable`은 방금 한 일을 되돌릴 수 있으면 `true`다. 그 뒤에 되돌렸는지는 반영하지 않는다.

## 대상 찾기

1. 이름의 공백과 대소문자 차이를 무시한다.
2. 이름이 정확히 같은 것이 있으면 그중에서, 없으면 말한 이름을 포함하는 것 중에서 고른다.
3. 하나면 그것이다. 둘 이상이면 `AMBIGUOUS`, 없으면 `NOT_FOUND`다. `all`이면 모두 고른다.

| 대상 | 찾는 범위 |
| --- | --- |
| 일정 | `date`가 있으면 그날 시작하는 것, 없으면 오늘부터 1년. `time`이 있으면 시작 시각이 같은 것 |
| 할 일 | 끝낸 한 번만 할 일을 뺀 전체. 이름이 맞는 것이 여럿일 때만 예정일이 `date`인 것으로 좁힌다. 이름 없이 `all`이면 예정일이 `date`(없으면 오늘)까지인 것이고, 지우기는 `date`가 없으면 전부다 |
| 장보기 | 아직 사지 않은 것 |
| 집에 있는 물건 | 전체 |

일정을 찾아 바꾸거나 지우려면 캘린더 연동과 `CALENDAR_INTEGRATION` 동의가 있어야 한다. 없으면 `NOT_ALLOWED`다. 일정 추가는 연동 없이도 된다.

휴대폰 캘린더에서 온 일정(`externalId`가 있음)은 바꾸거나 지우지 않고 `NOT_ALLOWED`로 답한다. 여기서 바꿔도 앱의 다음 동기화가 휴대폰의 값으로 되돌리기 때문이다.

## 확인

- 지우기와 대상이 2개 이상인 바꾸기는 `NEEDS_CONFIRM`으로 묻는다. 한 번에 50개까지다.
- 10분이 지나면 하지 않는다(`NOT_FOUND`).
- 그 사이 대상이 하나라도 바뀌었거나 없어졌으면 하지 않는다(`NOT_ALLOWED`).
- 새 명령이 오면 앞 요청의 확인 대기는 취소한다. 그 요청에 `CONFIRM`이나 `CANCEL`이 있으면 그 답을 따른다.
- `CONFIRM`과 `CANCEL`은 앞 요청이 물어본 것 모두에 답한다. 같은 요청에 든 명령은 확인하지 않는다.

## 되돌리기

- `UNDO`는 가장 최근 요청이 한 일을 모두 되돌린다. 가장 최근 것을 이미 되돌렸으면 더 앞의 것으로 넘어가지 않는다.
- 한 번만 된다. 되돌린 것을 다시 되돌릴 수 없다.
- 대상이 그 뒤에 바뀌었거나 없어졌으면 덮어쓰지 않고 `NOT_ALLOWED`로 답한다.
- 지운 것은 원래 값으로 다시 만든다. **ID는 바뀐다.** 앱은 되돌린 뒤 목록을 다시 불러온다.
  - 한 번만 할 일은 한 번만 할 일로 돌아온다.
  - 할 일의 완료 기록은 새 할 일로 옮긴다. 미룬 기록은 돌아오지 않는다.
  - 구매 기록과 생활 가이드가 가리키던 연결은 돌아오지 않는다.
  - 이미 알림이 간 일정이면 알림이 다시 갈 수 있다.

## 기록

- 요청의 결과, 명령, 바꾸기 전후 값을 24시간 둔다. 10분마다 기간이 지난 것을 지운다. 탈퇴하면 바로 지운다.
- 되돌리거나 취소한 일은 명령과 전후 값을 바로 비운다.
- 로그에는 `kind`, `status`, 걸린 시간만 남긴다.

일정, 할 일, 장보기, 집에 있는 물건은 모두 본인만 본다. 말로 바꿔도 가족에게 보이지 않는다.
