# 말로 시킨 일 명세

- 이슈: #275, #276, #278, #281, #283, #287, #288, #290, #301
- 결정: [ADR 0027](../adr/0027-ai-action-execution.md), [ADR 0029](../adr/0029-device-actions.md)

`AI_ACTIONS_ENABLED=true`일 때만 동작한다. 기본은 `false`이고, 그때 통화용 내부 API와 앱 API는 모두 `404`이고 채팅은 지금처럼 답만 한다.

통화 티켓에는 선택 클레임 `canAct: true`를 넣는다. `AI_ACTIONS_ENABLED`가 켜져 있고 `AI_ACTION_TOKEN`도 있을 때만 넣고, 아니면 클레임이 없다. AI 서비스는 모르는 클레임을 무시한다.

## 채팅

`POST /v1/ai-conversations`와 `POST /v1/ai-conversations/{conversationId}/messages`에서 말로 시키면 바로 실행하고 결과로 답한다. 음성 메시지, 부모 클론, 페르소나 대화도 같다. 바꾸는 것은 늘 요청한 회원 본인의 것이다.

요청에 선택 값 `requestId`(64자 이하)를 더했다. 넘으면 `400`이다.

```json
{ "question": "우유 추가하고 두부는 지워줘", "requestId": "5a1f0c2e-7a0b-4a52-8d8e-3b8f2b0d6c11" }
```

응답과 메시지 목록의 메시지에 `actions`(ActionResult 목록)를 더했다. 시킨 일이 없으면 `[]`이다. 나머지 값은 전과 같다.

```json
{
  "id": 412,
  "conversationId": 30,
  "role": "ASSISTANT",
  "content": "우유는 장보기에 넣었어. 두부는 정말 지울까?",
  "sources": [],
  "familySources": [],
  "suggestedTasks": [],
  "askParent": null,
  "personaId": null,
  "createdAt": "2026-12-24T01:20:00Z",
  "actions": [
    {
      "kind": "ADD_SHOPPING",
      "status": "DONE",
      "text": "장보기에 '우유'를 추가했어요.",
      "actionId": 101,
      "undoable": true,
      "candidates": []
    },
    {
      "kind": "DELETE_SHOPPING",
      "status": "NEEDS_CONFIRM",
      "text": "장보기에서 '두부'를 지울까요?",
      "actionId": 102,
      "undoable": false,
      "candidates": []
    }
  ]
}
```

### 앱이 보여 주는 규칙

| 조건 | 보여 줄 것 |
| --- | --- |
| `undoable`이 `true` | 되돌리기 (`POST /v1/ai-actions/{actionId}/undo`) |
| `status`가 `NEEDS_CONFIRM`이고 `actionId`가 있음 | 확인과 취소 (`/confirm`, `/cancel`) |
| `status`가 `WAITING_DEVICE`이고 `device`가 있음 | 폰이 실행하고 결과를 알린다([폰이 실행하는 명령](#폰이-실행하는-명령)) |
| `deepLink`가 있음 | `text`와 그 화면으로 가는 버튼 |
| 그 밖 | `text`만 |

결과는 메시지와 함께 저장해서 대화를 다시 열어도 보인다. 앱이 답을 받은 뒤 메시지 목록을 다시 불러오므로, 저장하지 않으면 되돌리기 버튼이 바로 사라진다. 읽을 때마다 지금 상태에 맞춘다.

| 지금 상태 | `status` | `actionId` | `undoable` |
| --- | --- | --- | --- |
| 했고 24시간이 지나지 않음 | `DONE` | 있음 | `true` |
| 되돌렸거나 24시간이 지남 | `DONE` | `null` | `false` |
| 물어본 지 10분이 지나지 않음 | `NEEDS_CONFIRM` | 있음 | `false` |
| 물어본 일을 그 뒤에 했고 24시간이 지나지 않음 | `DONE`. `text`도 한 일로 바뀐다 | 있음 | `true` |
| 물어본 일을 그 뒤에 했는데 되돌릴 수 없는 일임 | `DONE`. `text`도 한 일로 바뀐다 | `null` | `false` |
| 물어본 일을 취소했거나, 10분이 지났거나, 한 지 24시간이 지남 | `NEEDS_CONFIRM` | `null` | `false` |
| 생활 가이드를 만들기 시작했다고 답했고 다 만듦 | `DONE`. `text`가 만들었다는 글로 바뀐다 | 있음 | `true` |
| 생활 가이드를 만들기 시작했다고 답했는데 만들지 못함 | `FAILED` | `null` | `false` |

되돌렸는지와 24시간이 지났는지는 구분해 주지 않는다. 둘 다 되돌리기 버튼만 없어진다. 되돌린 결과는 `/undo`의 응답으로 보여 준다.

### 순서

1. 대화와 페르소나가 본인 것인지 확인한다.
2. AI의 `POST /v1/actions/plan`을 부른다. 그동안 답변에 넣을 [생활 정보](ai-conversation-list.md)를 함께 만든다. 이미 처리한 요청이면 부르지 않고 처음 결과를 쓴다.
3. 명령이 있으면 실행한다. 하나라도 `DONE`이면 생활 정보를 다시 만든다. 앞에서 만든 것은 낡은 값이다.
4. 결과를 `/v1/chat`의 `actionResults`에, plan의 `truncated`를 `actionsTruncated`에 넣어 답변을 받고, 답변과 결과를 저장한다.

- 결과를 넣은 답변은 생활 정보가 든 답변(`ai_message.personal`)이다. 부모에게 보내는 질문에 붙이지 않는다.
- 실행한 뒤 답변을 만들지 못하면(오류, 30초 초과) 결과의 `text`를 이어 붙인 답을 저장하고 `200`으로 돌려준다. 이 글은 회원 언어와 관계없이 한국어다. 실행한 일이 없으면 전처럼 오류다.
- 위급한 말에는 AI가 명령을 만들지 않아 답이 전과 같다.

### 지난 이야기에 못 찾았다고 답하지 않기

AI는 "주말에 등산 갔다 왔어"도 할 일을 다 했다는 말로 볼 수 있다. 그래서 아래를 모두 만족하는 결과는 뺀다. 답변 요청의 `actionResults`, 앱의 `actions`, 저장한 메시지에 모두 없다.

- `kind`가 `COMPLETE_TASK`, `CHECK_SHOPPING`, `CHECK_GUIDE_ITEM`, `PAY_BILL` 중 하나다
- `status`가 `NOT_FOUND`다
- 분명히 시킨 말("완료해줘", "표시해", "check off")이 아니다

남은 결과가 없으면 시킨 일이 없는 것과 같다. 평소처럼 답하고, 답변을 만들지 못하면 오류다. 통화용 내부 API는 결과를 빼지 않는다. 빼는 것은 AI 서비스가 한다.

### 5개를 넘게 시켰을 때

한 번에 앞의 5개만 실행한다. AI는 뒤의 것을 빼고 plan 응답에 `truncated: true`를 준다. 값이 없으면 `false`로 본다.

- `/v1/chat`에 `actionsTruncated: true`를 넘기면 AI가 나머지는 아직 못 했다고 답한다.
- 답변을 만들지 못해 결과의 `text`로 답할 때는 끝에 "한 번에 5개까지만 할 수 있어서 나머지는 아직 하지 못했어요. 다시 말해 주세요."를 붙인다.
- 앱의 `actions`에는 실행한 것만 있다. 나머지가 있다는 것은 답변의 글로만 알린다.
- 뺐는지는 저장하지 않는다. 그래서 [다시 보낸 요청](#다시-보낸-요청)의 답은 나머지를 말하지 않는다.

### 늘어나는 시간

| 말 | 늘어나는 시간 |
| --- | --- |
| 명령이 아닌 게 분명한 말. AI가 낱말로 거른다(AI의 측정에서 명령이 아닌 말의 86~92%) | plan 왕복에서 생활 정보를 만드는 시간을 뺀 만큼. 가짜 AI로 로컬에서 잰 중앙값은 기능을 껐을 때 41~46ms, 켜고 plan이 바로 답할 때 52ms, plan이 300ms 걸릴 때 342ms다. 생활 정보가 수십 ms면 plan 시간이 거의 그대로 더해진다 |
| 명령일 수 있어 AI가 모델에 묻는 말 | plan 시간에서 생활 정보를 만드는 시간을 뺀 만큼. plan은 보통 5초, 길어도 8초에 멈춘다 |
| 시킨 말 | 위에 실행 시간과 생활 정보를 다시 만드는 시간을 더한 만큼. 날씨는 캐시에 있으면 다시 부르지 않고, 없어도 2초까지만 기다린다 |

실행한 요청은 준비 2초, plan 8초, 다시 만들기 2초, 답변 30초를 모두 채워도 약 42초라 앱의 제한 60초 안에 끝난다.

### plan이 실패했을 때

답은 이어 간다. `503`이나 `504`(8초 초과 포함)이고 **분명히 시킨 말**("넣어줘", "취소해", "add")일 때만 아래 결과를 넣는다. 그 밖에는 결과 없이 전처럼 답한다.

```json
{ "kind": "UNKNOWN", "status": "FAILED", "text": "말한 일을 알아듣지 못해서 아무것도 하지 않았어요. 다시 말해 주세요.", "actionId": null, "undoable": false, "candidates": [] }
```

- AI의 계약(ai ADR 0012)은 plan이 실패하면 `FAILED`를 넣으라고 한다. 하지 않은 일을 했다고 답하지 않게 하려는 것이다. 그런데 `FAILED`가 있으면 AI는 반드시 "못 했다"고 답한다.
- AI는 "오늘 친구 만났어"처럼 지난 일을 말해도 다 한 일을 알리는 말일 수 있어 모델에 묻는다. 이때 모델이 늦으면 일상 이야기에 "못 했어"라고 답하게 되므로 시킨 말투를 한 번 더 본다.
- 대신 "우유 샀어"처럼 알리는 말의 plan이 실패하면 표시하지 않았다는 말 없이 답한다. 앱의 `actions`가 비어 있다.
- `404`나 `422`처럼 계약이 맞지 않는 오류는 전처럼 답하고 서버 로그에만 남긴다.

### "응"과 "취소해 줘"

plan 요청의 `pending`과 `canUndo`는 server의 기록에서 채운다.

- `pending`은 1000자까지 보내고 넘는 뒤는 자른다. AI가 "응"이 무엇의 답인지 아는 데만 쓰고 회원에게 읽어 주지 않는다. 확인하면 server가 저장한 글 전체로 한다.
- `pending`은 **이 대화의 바로 앞 답변이 물어본 일**이고 아직 10분이 지나지 않았을 때만 넣는다. 통화나 다른 대화에서 물어본 일, 물어본 뒤 다른 이야기를 한 일은 넣지 않는다. 다른 물음에 한 "응"으로 지우지 않게 하려는 것이다. 그런 일은 다시 말하거나 앱의 확인 버튼으로 한다.
- `canUndo`는 채팅과 통화를 가리지 않고 회원이 가장 최근에 한 일을 되돌릴 수 있는지다. `UNDO`가 되돌리는 대상과 같다. 그래서 통화에서 한 일을 채팅에서 "방금 거 취소해줘"로 되돌릴 수 있다.

### 다시 보낸 요청

앱은 질문마다 `requestId`를 새로 만들고, **같은 질문을 다시 보낼 때는 같은 값을 보낸다.** 24시간 안에 이미 처리한 값이면 실행하지 않고 처음 결과로 답한다. 새 질문에 쓰던 값을 다시 쓰면 실행되지 않는다. 대화에는 질문과 답이 한 번 더 남는다.

`requestId`가 없으면 아래까지만 막는다.

| 다시 보낸 때 | 두 번 실행되는지 |
| --- | --- |
| 이어서 하는 대화에서 앞 요청의 답변이 저장되기 전 | 막는다. 마지막 메시지와 질문이 같으면 같은 요청으로 본다 |
| 앞 요청의 답변이 저장된 뒤(앱이 응답만 못 받음) | 막지 못한다. 일부러 한 번 더 시킨 말과 구분할 수 없다 |
| 새 대화의 첫 질문 | 막지 못한다 |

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
      "text": "장보기에서 '우유'를 지울까요?",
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

### 노하우, 가족 레시피, 생활 가이드

| kind | 꼭 필요한 값 | 쓰는 값 | 하는 때 | 되돌리기 |
| --- | --- | --- | --- | --- |
| `ADD_TIP` | `title`, `body` | | 확인 뒤 | 됨. 올린 글을 지운다 |
| `UPDATE_TIP` | `title`, 바꿀 값 하나 이상 | `newTitle`, `body` | 확인 뒤 | 안 됨 |
| `DELETE_TIP` | `title` | | 확인 뒤 | 안 됨 |
| `SAVE_TIP` | `title` | | 바로 | 됨 |
| `UNSAVE_TIP` | `title` | | 바로 | 됨. 그사이 글이 내려갔으면 안 된다 |
| `ADD_FAMILY_RECIPE` | `title`, 레시피면 `ingredients`와 `steps`, 팁이면 `body` | 레시피의 `body`(설명) | 확인 뒤 | 됨. 올린 글을 지운다 |
| `UPDATE_FAMILY_RECIPE` | `title`, 바꿀 값 하나 이상 | `newTitle`, `body`, `ingredients`, `steps` | 확인 뒤 | 안 됨 |
| `DELETE_FAMILY_RECIPE` | `title` | | 확인 뒤 | 안 됨 |
| `ADD_GUIDE` | `title`(알고 싶은 것. 200자 이하) | | 바로. [뒤에서 만든다](#생활-가이드-만들기) | 됨 |
| `DELETE_GUIDE` | `title` | | 확인 뒤 | 됨. 체크와 출처까지 돌아온다 |
| `CHECK_GUIDE_ITEM` | `body`(항목) | `title`(가이드 이름) | 바로 | 됨 |

```json
{
  "kind": "ADD_FAMILY_RECIPE",
  "title": "된장찌개",
  "ingredients": [{ "name": "두부", "quantity": "반 모" }, { "name": "된장" }],
  "steps": ["물을 끓인다", "된장을 풀고 두부를 넣는다"]
}
```

- `body`는 글자, `ingredients`는 `{ name, quantity? }` 목록, `steps`는 글자 목록이다. **AI 서비스의 명령 계약에도 같은 이름과 형식으로 넣는다.** 비었거나 `[]`이면 말하지 않은 것으로 본다.
- `ingredients`나 `steps`가 있으면 가족 레시피, 둘 다 없으면 가족 팁으로 올린다.
- 고칠 때 `body`, `ingredients`, `steps`는 전체를 바꾼다. 말하지 않은 값은 그대로 둔다. 재료 하나만 더하려면 AI가 재료 전체를 보내야 한다.
- 고치기는 `all`을 받지 않는다. 말한 글을 여러 글에 덮어쓰지 않게 하나로 좁힐 때까지 `AMBIGUOUS`다. `SAVE_TIP`도 같다.
- 길이, 전화번호와 이메일 금지 같은 규칙은 화면에서 쓸 때와 같다. 어기면 묻지 않고 `INVALID`로 이유를 알린다. 올린 노하우는 화면에서 쓴 것과 똑같이 검토를 받는다.
- 공개하거나 가족과 나눈 글을 고치거나 지우면 검토 결과, 가족의 승인, 다른 사람의 저장이 없어지고 되살릴 수 없다. 그래서 되돌리지 않고, 묻는 글에 "되돌릴 수 없어요"를 넣는다.
- 이미 저장한 노하우를 저장하라고 하면 `NOT_ALLOWED`다.

### 생활 가이드 만들기

가이드는 AI가 만들어 수십 초가 걸린다. 채팅과 통화가 기다리지 않게 `ADD_GUIDE`는 만들기 시작했다고 바로 답한다.

1. `DONE`과 "'욕실 청소' 생활 가이드를 만들기 시작했어요. 잠시 뒤 노하우에서 볼 수 있어요."로 답한다. `undoable`은 `true`다.
2. server가 3초마다 시작한 것을 찾아 만든다. 트랜잭션 밖에서 AI를 부른다. 서버를 다시 띄워도 이어서 만든다.
3. 다 되면 종류가 `AI`인 알림을 회원 언어로 보낸다. `deepLink`는 `/knowhow/guides/{guideId}`다. 만들지 못하면 못 만들었다고 알리고 다시 시도하지 않는다. 그때 `deepLink`는 없다.

만들기 전이나 만드는 중에 되돌리거나 탈퇴하면 만든 것을 버리고 알리지 않는다.

### 고정 지출, 질문과 답, 소식, 고치기

| kind | 꼭 필요한 값 | 쓰는 값 | 하는 때 | 되돌리기 |
| --- | --- | --- | --- | --- |
| `ADD_BILL` | `title`, `amount`, `dayOfMonth` | | 바로 | 됨 |
| `UPDATE_BILL` | `title`, 바꿀 값 하나 이상 | `newTitle`, `amount`, `dayOfMonth` | 바로 | 됨 |
| `PAY_BILL` | `title` | | 바로 | 됨 |
| `DELETE_BILL` | `title` | | 확인 뒤 | 됨. 낸 기록까지 돌아온다 |
| `ASK_PARENT` | `body` | `person` | 확인 뒤 | 됨. 질문을 지운다. 답이 달렸으면 안 된다 |
| `ANSWER_PARENT` | `body` | `person`, `title`(질문의 일부) | 확인 뒤 | 안 됨 |
| `ADD_POST` | `body` | `person` | 확인 뒤. 글만 된다 | 됨. 올린 글을 지운다. 그 뒤에 글이나 사진을 바꿨으면 안 된다 |
| `UPDATE_POST` | `title`(지금 글의 일부), `body` | | 확인 뒤 | 됨. 전의 글로 바꾼다 |
| `DELETE_POST` | `title`(글의 일부) | | 확인 뒤 | 안 됨 |
| `UPDATE_TASK` | `title`, 바꿀 값 하나 이상 | `newTitle`, `repeatDays` | 바로 | 됨. 마지막 완료와 예정일도 돌아온다 |
| `UPDATE_SHOPPING`, `UPDATE_PANTRY` | `title`, 바꿀 값 하나 이상 | `newTitle`, `quantity` | 바로 | 됨 |

```json
{ "kind": "ASK_PARENT", "person": "엄마", "body": "된장찌개 간은 어떻게 맞춰?" }
```

- `person`은 받을 사람의 이름이나 호칭, `amount`는 원 단위 정수, `dayOfMonth`는 1~31의 정수다. **AI 서비스의 명령 계약에도 같은 이름과 형식으로 넣는다.**
- 길이 제한은 화면에서 쓸 때와 같다. 질문 1000자, 답 5000자, 소식 500자다. 어기면 묻지 않고 `INVALID`다. 묻는 글 전체도 2000자를 넘을 수 없어([확인](#확인)) 말로 하는 답은 5000자보다 짧아야 한다.
- 고치기와 `ANSWER_PARENT`는 `all`을 받지 않는다. 하나로 좁힐 때까지 `AMBIGUOUS`다.
- `UPDATE_*`는 바뀐 값을 `text`로 알린다. `'월세' 고정 지출을 고쳤어요. 바뀐 값: 금액 550,000원, 매달 20일`
- 질문과 소식의 알림은 저장을 커밋한 뒤에 보낸다. 되돌려도 이미 간 알림은 지우지 못한다. 그래서 `'엄마'에게 보낸 질문을 지웠어요. 이미 간 알림은 남아요.`로 답한다.
- 말로 한 답은 가족 지식에 넣지 않는다. 넣으려면 화면에서 동의한다.
- 집에 있는 물건의 이름을 이미 있는 이름으로 바꾸면 `NOT_ALLOWED`다.

#### 냈다고 한 납부일

`PAY_BILL`은 날짜를 받지 않는다. server가 아래 순서로 고른다.

1. 이번 달 납부일이 지났고 아직 내지 않았으면 그날이다. 늦게 낸 것을 다음 달 것으로 표시하면 다음 달 알림이 사라지기 때문이다.
2. 아니면 지난 납부일과 다음 납부일 중 오늘과 가까운 날이다. 이미 냈으면 `NOT_ALLOWED`다.

어느 날인지 `text`로 알린다. `'월세' 고정 지출을 냈다고 표시했어요. 12월 25일 납부일이고 다음 납부일은 2027년 1월 25일이에요.` `all`이면 아직 내지 않은 것만 확인하고 표시한다.

#### 받을 사람

| 명령 | 받을 수 있는 사람 | `person`이 없으면 |
| --- | --- | --- |
| `ASK_PARENT` | 부모로 연결된 사람 | 부모가 한 분이면 그분 |
| `ANSWER_PARENT` | 답을 기다리는 질문을 한 자녀 | 그런 질문이 하나면 그 질문 |
| `ADD_POST` | 내가 일상 공유를 켠 사람. 친구도 들어간다 | 모두. 앱의 글쓰기 화면과 같다 |

- 표시 이름은 [대상 찾기](#대상-찾기)와 같은 규칙으로 견준다. 끝의 "님"은 뺀다.
- "엄마", "아버지" 같은 호칭은 표시 이름에 든 호칭, 클론을 만들 때 정한 호칭 순서로 찾는다. 둘 다 없으면 다른 호칭으로 부르는 부모를 뺀 나머지가 한 분일 때만 그분이다. "딸", "아들"은 자녀가 한 명일 때만 그 사람이다.
- 소식은 "가족"(친구를 뺀 모두), "친구들", "부모님", "모두"와 쉼표로 이은 여러 사람(`"엄마, 아빠"`)도 받는다.
- 한 사람으로 정하지 못하거나 맞는 사람이 없으면 보내지 않고 `AMBIGUOUS`다. `candidates`에 받을 수 있는 사람의 이름을 준다.
- 받을 수 있는 사람이 한 명도 없으면 `NOT_ALLOWED`다. 답할 질문이 없으면 `NOT_FOUND`다.
- 받은 질문은 다른 사람의 글이다. 물어본 사람이나 회원이 `FAMILY_CONNECT` 동의를 철회했으면 AI가 다루지 않으므로 답할 질문에서 뺀다. 화면에서는 전처럼 답할 수 있다. 내 질문과 소식은 화면과 같이 이 동의를 보지 않는다([가족 공유](family-sharing.md)).

설정, 계정, 동의, 연결과 초대, 음성과 페르소나 만들기, 신고, 운영자 기능, 사진 올리기는 말로 하지 않는다.

### ADD_TASK의 반복

`repeatDays`는 1 이상의 정수이고 선택 값이다. **AI 서비스(mom-is-here-ai)의 명령 계약에도 같은 이름과 형식으로 넣는다.** `UPDATE_TASK`에서는 새 반복 주기다. 다른 `kind`에서는 쓰지 않는다. 분류는 항상 `OTHER`다.

| 회원의 말 | 명령 | 결과 |
| --- | --- | --- |
| "내일 세탁소 들르기 추가해줘" | `date` | 그날 [한 번만 할 일](routine.md) |
| "택배 부치기 추가해줘" | 둘 다 없음 | 오늘 한 번만 할 일. 날짜가 없으면 브리핑과 잔소리에 나오지 않아 잊기 쉬우므로 오늘로 한다 |
| "3일마다 화분에 물 주기 추가해줘" | `repeatDays: 3` | 3일마다 반복. 첫 예정일은 3일 뒤다 |
| "금요일부터 매주 이불 빨래" | `date`, `repeatDays: 7` | 7일마다 반복. 첫 예정일은 `date`다 |

- AI는 회원이 반복한다고 말했을 때만 `repeatDays`를 보낸다. "매일"은 1, "매주"는 7이다. 짐작해서 채우지 않는다.
- `repeatDays`가 1보다 작거나 `date`가 지난 날이면 `INVALID`다. 숫자가 아니면 JSON 형식이 틀린 것이라 요청 전체가 `400`이다.
- `text`로 한 번인지 며칠마다인지 알린다. 1일마다는 "매일", 7일마다는 "매주"로 적는다.
  - `'세탁소 들르기' 할 일을 추가했어요. 한 번만 하고 예정일은 12월 24일이에요.`
  - `'이불 빨래' 할 일을 추가했어요. 매주 반복하고 다음 예정일은 12월 25일이에요.`

## ActionResult

| status | 뜻 | `actionId` |
| --- | --- | --- |
| `DONE` | 했다 | 있음 |
| `NEEDS_CONFIRM` | 아직 하지 않았다. 확인이 필요하다 | 있음 |
| `WAITING_DEVICE` | 아직 하지 않았다. 폰에 맡겼고 결과를 기다린다. `device`에 폰이 할 일이 있다 | 있음 |
| `AMBIGUOUS` | 후보가 둘 이상이거나, 받을 사람이 분명하지 않다. `candidates`에 5개까지 준다 | |
| `NOT_FOUND` | 대상이나 되돌릴 일이 없다 | |
| `INVALID` | 값이 없거나 틀리다. 모르는 `kind`도 이것이다 | |
| `NOT_ALLOWED` | 규칙 때문에 하지 않았다. 이유는 `text`에 있다 | |
| `FAILED` | 저장하지 못했다 | |

- `DONE`이 아니면 하지 않은 것이다. 받는 쪽은 모르는 `status`도 하지 않은 것으로 다룬다.
- `kind`는 실제로 한 일이나 확인을 기다리는 일이다. [일정인지 할 일인지](#일정인지-할-일인지) 가려 바꾸면 명령의 `kind`와 다르다. 그 밖의 `status`에서는 명령의 `kind` 그대로다.
- `text`는 사실만 적은 한국어 글이다. AI는 이 글과 다르게 했다고 말하면 안 된다.
- 값이 빠진 `INVALID`는 `text`의 끝이 정해져 있다. "이름을", "날짜를", "시각을", "내용을", "금액을", "내는 날을" 뒤에 " 알려 주세요."가 붙고, 바꿀 값이 없으면 "무엇을 어떻게 바꿀지 알려 주세요."다. AI가 이 끝을 보고 무엇을 되물을지 정하므로 바꾸려면 AI 서비스와 함께 바꾼다.
- 이름은 늘 작은따옴표로 감싼다. AI가 답변을 결과와 견줄 때 그 이름을 본다. AI가 글을 따라 말하므로 장보기와 집에 있는 물건은 "장보기에서 '우유'를 지울까요?"처럼 말하는 순서로 적는다.
- `undoable`은 방금 한 일을 되돌릴 수 있으면 `true`다. 그 뒤에 되돌렸는지는 반영하지 않는다. 채팅 메시지의 `actions`만 지금 상태에 맞춰 준다.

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
| 노하우 고치기와 지우기 | 내가 쓴 것 최근 1000개 |
| 노하우 저장 | 게시된 노하우 전체. 제목이 짧은 것부터 50개까지 본다 |
| 노하우 저장 취소 | 내가 저장한 것 최근 1000개 |
| 가족 레시피와 팁 | 내가 올린 것. 가족이 올린 것은 고치거나 지우지 못한다 |
| 생활 가이드 | 내 것 최근 100개 |
| 생활 가이드 항목 | 위 가이드의 체크하지 않은 준비물, 단계, 마무리 확인 |
| 고정 지출 | 전체 |
| 받은 질문 | 아직 답하지 않은 것 중 지금 연결된 자녀의 것. 후보는 "된장찌개 간은? (민지)"처럼 준다 |
| 소식 | 내가 올린 것. 글로 찾는다 |

### 일정인지 할 일인지

AI는 회원의 목록을 몰라 "모임 미뤄줘"의 모임이 일정인지 할 일인지 틀릴 수 있다. `title`이 있는 `POSTPONE_TASK`와 `UPDATE_EVENT`는 server가 실제로 있는 쪽으로 다룬다. 지우기와 완료는 종류를 바꾸지 않는다.

이 두 명령으로 할 일은 날짜만 바꿀 수 있다. 할 일의 이름은 `UPDATE_TASK`로 바꾼다. 그래서 `time`, `newTime`, `endTime`, `newTitle` 중 하나라도 있으면 일정으로 본다.

| 명령 | 맞는 것 | 하는 일 |
| --- | --- | --- |
| `POSTPONE_TASK` | 일정만 | `UPDATE_EVENT` |
| `POSTPONE_TASK`에 `newTime` 등이 있음 | 일정. 할 일도 있을 수 있다 | `UPDATE_EVENT` |
| `POSTPONE_TASK`에 `newTime` 등이 있음 | 할 일만 | `POSTPONE_TASK`. 새 시각은 쓰지 않는다 |
| `UPDATE_EVENT`가 `newDate`만 바꿈 | 할 일만. `date`가 있으면 예정일이 그날이어야 한다 | `POSTPONE_TASK` |
| 날짜만 바꾸는 둘 다 | 일정과 할 일 모두 | `AMBIGUOUS`. 후보는 "요가 (할 일 12월 23일)", "요가 (12월 24일 19:00)"처럼 준다 |

둘 다 맞아도 아래면 묻지 않는다.

- 이름이 정확히 같은 것이 명령의 종류에만 있으면 명령대로 한다. 할 일 "빨래"가 있으면 일정 "빨래방 예약"은 보지 않는다.
- `date`가 있고 예정일이 그날인 할 일이 없으면 그날의 일정이다.

바꾼 종류의 규칙을 그대로 따른다. 휴대폰 일정은 `NOT_ALLOWED`이고, 여러 개면 확인하고, 할 일은 앞당기지 못한다. 캘린더 연동이나 동의가 없으면 일정을 보지 않고 할 일만 찾는다.

### 일정의 규칙

일정을 찾아 바꾸거나 지우려면 캘린더 연동과 `CALENDAR_INTEGRATION` 동의가 있어야 한다. 없으면 `NOT_ALLOWED`다. 일정 추가는 연동 없이도 된다.

휴대폰 캘린더에서 온 일정(`externalId`가 있음)은 바꾸거나 지우지 않고 `NOT_ALLOWED`로 답한다. 여기서 바꿔도 앱의 다음 동기화가 휴대폰의 값으로 되돌리기 때문이다.

## 확인

- 지우기, 대상이 2개 이상인 바꾸기, 다른 사람에게 보이는 글을 올리거나 고치는 일은 `NEEDS_CONFIRM`으로 묻는다. 한 번에 50개까지다.
- 다른 사람에게 보이는 글은 제목, 볼 수 있는 사람, 내용을 이 순서로 `text`에 넣는다. 듣지 못한 내용을 확인하지 않게 제목과 내용은 자르지 않고 전체를 넣는다. 줄바꿈만 한 칸으로 바꾼다.
  - `'얼룩 빼기' 노하우를 올릴까요? 검토를 거쳐 모든 사용자에게 공개돼요. 내용: 과탄산소다를 풀어 담가 둔다.`
  - `'된장찌개' 가족 레시피를 올릴까요? 연결된 가족도 볼 수 있어요: 엄마, 아빠. 내용: 재료 두부 반 모, 된장 / 순서 1. 물을 끓인다`
- 질문, 답, 소식은 받는 사람을 맨 앞에 적는다. 소식처럼 여럿이면 세 명까지 적고 "외 N명"을 붙인다.
  - `'엄마'에게 질문을 보낼까요? 보내면 바로 알림이 가요. 내용: 된장찌개 간은 어떻게 맞춰?`
  - `'민지'의 질문 '된장찌개 간은 어떻게 맞춰?'에 답을 보낼까요? 보내면 되돌릴 수 없어요. 내용: 국간장 한 숟갈`
  - `'엄마', '아빠'에게 소식을 올릴까요? 올리면 바로 알림이 가요. 내용: 오늘 김장했어요`
- 묻는 글 전체는 2000자까지다. AI 서비스가 다른 사람에게 보이는 글의 `NEEDS_CONFIRM`을 2000자까지 읽기 때문이다. 넘으면 자르지 않고 `INVALID`이며 아무것도 저장하지 않는다. `text`는 "글이 너무 길어서 말로는 보내거나 올릴 수 없어요. 앱에서 직접 써 주세요."다. AI는 이 글에 되묻지 않는다.
- 물어본 뒤에 받거나 볼 사람이 늘거나 줄거나 이름이 바뀌었으면 하지 않는다(`NOT_ALLOWED`). 연결 끊기, 일상 공유 끄기, 동의 철회도 같다. 이름이 같아도 다른 회원이면 바뀐 것이다. 다시 말하면 바뀐 사람으로 묻는다.
- 10분이 지나면 하지 않는다(`NOT_FOUND`).
- 그 사이 대상이 하나라도 바뀌었거나 없어졌으면 하지 않는다(`NOT_ALLOWED`).
- 새 명령이 오면 앞 요청의 확인 대기는 취소한다. 그 요청에 `CONFIRM`이나 `CANCEL`이 있으면 그 답을 따른다.
- 말로 한 확인은 채팅과 통화를 가리지 않는다. 다만 채팅은 바로 앞 답변이 물어본 일에만 확인을 받는다([채팅](#채팅)).
- `CONFIRM`과 `CANCEL`은 앞 요청이 물어본 것 모두에 답한다. 같은 요청에 든 명령은 확인하지 않는다.

## 되돌리기

- `UNDO`는 가장 최근 요청이 한 일을 모두 되돌린다. 되돌릴 수 없는 일은 `NOT_ALLOWED`로 이유를 알리고 나머지만 되돌린다. 가장 최근 것을 이미 되돌렸으면 더 앞의 것으로 넘어가지 않는다.
- 한 번만 된다. 되돌린 것을 다시 되돌릴 수 없다.
- 대상이 그 뒤에 바뀌었거나 없어졌으면 덮어쓰지 않고 `NOT_ALLOWED`로 답한다.
- 지운 것은 원래 값으로 다시 만든다. **ID는 바뀐다.** 앱은 되돌린 뒤 목록을 다시 불러온다.
  - 한 번만 할 일은 한 번만 할 일로 돌아온다.
  - 할 일의 완료 기록은 새 할 일로 옮긴다. 미룬 기록은 돌아오지 않는다.
  - 구매 기록과 생활 가이드가 가리키던 연결은 돌아오지 않는다.
  - 이미 알림이 간 일정이면 알림이 다시 갈 수 있다.

## 폰이 실행하는 명령

알람, 문자, 전화, 다른 앱 열기, 배달 담기는 폰이 한다. server는 폰이 할 일을 주고 폰이 알린 결과를 기록한다. **폰이 성공을 알리기 전에는 `DONE`이 아니다.**

`AI_ACTIONS_ENABLED`와 `AI_DEVICE_ACTIONS_ENABLED`가 모두 `true`일 때만 동작한다. 기본은 꺼짐이고, 그때 이 명령은 모르는 `kind`와 같이 `INVALID`다.

사용자가 말하기 전에 알람을 먼저 권하는 일은 [깨워줄지 묻는 제안](wake-up-proposal.md)에 있다.

### 앱이 할 수 있는 일

앱은 채팅을 보낼 때(`POST /v1/ai-conversations`, `POST /v1/ai-conversations/{conversationId}/messages`)와 통화를 시작할 때(`POST /v1/ai-calls`) 선택 값 `deviceCapabilities`를 보낸다.

```json
{ "question": "7시에 깨워줘", "requestId": "…", "deviceCapabilities": ["ALARM", "SMS", "OPEN_APP"] }
```

| 값 | 할 수 있는 kind |
| --- | --- |
| `ALARM` | `SET_ALARM`, `CANCEL_ALARM` |
| `SMS` | `SEND_SMS` |
| `CALL` | `CALL_CONTACT` |
| `OPEN_APP` | `OPEN_APP` |
| `DELIVERY_CART` | `FILL_DELIVERY_CART` |

사용자가 설정에서 켰고 폰 권한도 있는 것만 보낸다. `ALARM`은 설정에 없으므로 권한만 본다. 모르는 값은 무시하고, 20개를 넘으면 `400`이다. 말로 켤 수는 없다.

| 앱이 보낸 값 | 폰 명령을 시키면 |
| --- | --- |
| 필드가 없음 | 전과 같다. server가 AI에 폰 명령을 알리지 않아 명령이 만들어지지 않는다. 그래도 명령이 오면 `NOT_ALLOWED`와 "이 폰에서는 아직 할 수 없는 일이에요."로 답한다 |
| `[]`이거나 그 일이 없음 | `NOT_ALLOWED`. 설정에서 켜 달라고 답하고 `deepLink`에 `/my/phone-agent`를 준다. 알람이면 `deepLink`가 없다 |
| 그 일이 있음 | 아래 순서대로 한다 |

**앱은 모두 꺼져 있으면 필드를 빼지 않고 `[]`를 보낸다.** 빼면 옛 앱과 구분할 수 없어 설정을 안내하지 못한다.

통화에서는 통화를 시작할 때 보낸 값을 끝까지 쓴다. 통화 중에 설정을 끄면 앱이 실행하지 않고 `NO_PERMISSION`을 알린다.

### 순서

1. 명령을 확인한다. 물어야 하는 일이면 `NEEDS_CONFIRM`이고 `device`는 없다. 말이나 `/confirm`으로 확인하면 2로 간다. 말로 확인할 때는 그 말을 보낸 앱의 `deviceCapabilities`도 본다.
2. `WAITING_DEVICE`와 `device`, `actionId`를 준다. `/confirm`과 `CONFIRM`의 결과도 같다.
3. 앱이 `expiresAt` 전에 실행을 시작한다. `actionId`마다 한 번만 한다. 시작하기 직전에 설정과 권한을 다시 확인한다.
4. 앱이 `POST /v1/ai-actions/{actionId}/device-result`로 결과를 알린다.

```json
{
  "kind": "SET_ALARM",
  "status": "WAITING_DEVICE",
  "text": "12월 25일 07:00 '운동' 알람을 폰에 맞출게요.",
  "actionId": 201,
  "undoable": false,
  "candidates": [],
  "device": {
    "kind": "SET_ALARM",
    "expiresAt": "2026-12-24T00:39:54.655Z",
    "at": "2026-12-24T22:00:00Z",
    "label": "운동"
  }
}
```

- `expiresAt`은 준 때부터 2분이다. 지나면 `device`가 없어지고 `FAILED`와 "확인하지 못했어요"로 바뀐다. 다시 보낸 요청에도 `device`를 주지 않는다.
- `device`와 `deepLink`는 있을 때만 응답에 넣는다. 다른 명령의 결과는 전과 같은 모양이다.
- `actionId`는 기다리는 동안과 되돌릴 수 있을 때만 있다. 그 밖에는 `null`이다.
- 대화를 다시 열어도 지금 상태로 보인다. 24시간이 지나 기록을 지우면 `WAITING_DEVICE`로 남지만 `actionId`와 `device`가 없다. 결과를 이제 볼 수 없다고 `text`에 적는다.
- 같은 일이 물어본 메시지와 확인한 메시지에 함께 보일 수 있다. `actionId`가 같으므로 한 번만 실행한다.

### 명령의 값

알람은 `date`, `time`, `title`, `all`을 쓴다. 나머지 값은 `device` 안에 넣는다. **AI 서비스의 명령 계약에도 같은 이름과 형식으로 넣는다.**

| kind | 꼭 필요한 값 | 쓰는 값 | 하는 때 | 되돌리기 |
| --- | --- | --- | --- | --- |
| `SET_ALARM` | `time` | `date`, `title`(알람 이름), `device.amPmUnclear` | 바로 | 됨. 폰이 지운다 |
| `CANCEL_ALARM` | | `date`, `time`, `all`, `device.amPmUnclear` | 바로. `all`이면 확인 뒤 | 안 됨 |
| `SEND_SMS` | `device.name`, `device.body` | | 확인 뒤 | 안 됨 |
| `CALL_CONTACT` | `device.name` | | 확인 뒤 | 안 됨 |
| `OPEN_APP` | `device.app` | 아래 표 | 바로 | 안 됨 |
| `FILL_DELIVERY_CART` | `device.store`, `device.items` | | 확인 뒤 | 안 됨 |

```json
[
  { "kind": "SET_ALARM", "time": "07:00", "title": "운동" },
  { "kind": "SEND_SMS", "device": { "name": "민수", "body": "나 십 분 늦어" } },
  { "kind": "OPEN_APP", "device": { "app": "TRAIN", "train": { "from": "서울", "to": "부산", "date": "2026-12-25", "time": "09:00", "people": 2 } } },
  { "kind": "FILL_DELIVERY_CART", "device": { "store": "할매집", "items": [{ "name": "김치찌개", "quantity": 1, "options": ["안 맵게"] }] } }
]
```

알람:

- `date`가 없으면 다음에 오는 그 시각이다. 지난 시각과 30일이 넘는 날은 `INVALID`다.
- 오전인지 오후인지 분명하지 않으면 AI가 `amPmUnclear: true`를 보낸다. server는 `AMBIGUOUS`와 후보("오전 7시", "오후 7시")를 준다.
- "30분 뒤"는 AI가 날짜와 시각으로 바꿔 보낸다. 반복하는 알람(`repeatDays`)은 `NOT_ALLOWED`다.
- 알람 목록은 폰에만 있다. `CANCEL_ALARM`은 말한 날짜와 시각을 그대로 폰에 주고 폰이 찾는다. 둘 다 없고 `all`도 아니면 맞춘 알람이 하나일 때만 지운다. 여럿이면 `MANY_ALARMS`를 알린다.

문자와 전화:

- 받는 사람은 이름만 다룬다. 번호는 폰이 연락처에서 찾는다. 숫자가 7개 이상이거나 글자가 없는 이름은 `NOT_ALLOWED`다. 긴급번호와 유료 번호는 폰이 번호를 찾은 뒤에 막고 `NUMBER_BLOCKED`를 알린다.
- 문자는 받는 사람과 내용 전체를 `text`에 넣어 묻는다. AI가 폰 명령의 글은 300자까지만 읽으므로 묻는 글이 300자를 넘으면 `INVALID`다. 배달 담기도 같다.
- `CALL_CONTACT`의 성공은 전화 화면을 연 것이다. 걸었다고 하지 않는다.

앱 열기와 배달:

| `app` | 꼭 필요한 값 | 쓰는 값 |
| --- | --- | --- |
| `MAP_ROUTE` | `destination` | |
| `MAP_SEARCH`, `VIDEO`, `SHOPPING` | | `query` |
| `TAXI` | | `destination` |
| `TRAIN` | | `train`(`from`, `to`, `date`, `time`, `people` 1~10) |

- `query`가 없으면 `device`에도 `query`가 없다. 폰은 그 앱의 첫 화면을 연다. `text`는 "영상 앱을 폰에서 열게요."처럼 적는다(#306).
- 앱을 여는 것까지만 한다. 예매, 호출, 주문은 앱에서 직접 해야 한다고 `text`에 적는다.
- 목적지의 좌표는 주지 않는다. server에 장소를 좌표로 바꾸는 기능이 없다.
- `items`는 5가지까지, `quantity`는 1~10이고 없으면 1이다. 주문과 결제는 하지 않는다.

### 폰이 받는 `device`

| `kind` | 값 |
| --- | --- |
| `SET_ALARM` | `at`(UTC 시각), `label` |
| `CANCEL_ALARM` | `alarmActionId`가 있으면 그 `actionId`로 맞춘 알람 하나. 없으면 `date`와 `time`(한국 시각), `all`에 맞는 것 |
| `SEND_SMS` | `name`, `body` |
| `CALL_CONTACT` | `name` |
| `OPEN_APP` | `app`, `destination`, `query`, `train` |
| `FILL_DELIVERY_CART` | `store`, `items` |

모두 `expiresAt`이 있다. 없는 값은 필드가 없다.

### 결과 알리기

`POST /v1/ai-actions/{actionId}/device-result`. 로그인이 필요하다.

```json
{ "result": "FAILED", "reason": "CONTACT_NOT_FOUND" }
```

| `result` | 뜻 | 바뀐 `status` |
| --- | --- | --- |
| `SUCCESS` | 했다 | `DONE` |
| `REJECTED` | 사용자가 폰에서 하지 않기로 했다 | `NOT_ALLOWED` |
| `NO_PERMISSION` | 권한이 없거나 설정이 꺼졌다. 알람이 아니면 `deepLink`를 준다 | `NOT_ALLOWED` |
| `FAILED` | 하지 못했다 | `FAILED`. `reason`에 따라 다르다 |
| `UNKNOWN` | 앱은 열었지만 끝까지 했는지 폰도 모른다. Android의 문자 앱이 그렇다 | `FAILED` |

`reason`은 `FAILED`일 때만 쓰는 선택 값이다. `CONTACT_NOT_FOUND`, `NUMBER_BLOCKED`, `NO_SIM`, `APP_NOT_INSTALLED`, `ALARM_NOT_FOUND`, `MANY_ALARMS`, `STORE_NOT_FOUND`, `MENU_NOT_FOUND`, `SOLD_OUT`, `OPTION_REQUIRED`, `OTHER_STORE_IN_CART`, `STOPPED` 중 하나다. 다른 값은 버린다. 번호, 연락처, 화면 내용은 보내지 않는다.

- 응답은 `200`과 ActionResult 하나다. `text`에 이유와 할 일이 있다. 앱은 이 글을 보여 준다.
- 처음 알린 결과만 남는다. 다시 알리면 바꾸지 않고 그 결과를 준다. 응답을 받지 못했으면 같은 결과를 다시 보낸다.
- 2분이 지난 뒤에 와도 받는다. 제때 시작한 일이 늦게 끝났거나 통신이 끊겼을 수 있다.
- 없거나, 다른 회원의 것이거나, 24시간이 지났거나, 폰에 준 적이 없으면(확인하기 전 포함) `404`다. `result`가 없거나 틀리면 `400`이다.

### 알람 되돌리기

`/undo`나 `UNDO`로 알람을 되돌리면 `WAITING_DEVICE`와 `CANCEL_ALARM`을 준다. **`actionId`는 새 값이고** `alarmActionId`가 되돌릴 알람이다. 폰이 성공을 알리면 되돌린 것이다. 실패하거나 시간이 지나면 알람은 남고 다시 되돌릴 수 있다. 이미 울린 알람은 `NOT_ALLOWED`다.

폰이 결과를 알리기 전에는 되돌리지 않는다. 그때 `UNDO`는 그 앞에 한 다른 일을 대신 되돌리지 않고 `NOT_ALLOWED`로 답한다. `/cancel`도 폰에 준 뒤에는 `NOT_ALLOWED`다.

### 알람의 목소리

`POST /v1/ai-actions/{actionId}/voice`. 로그인이 필요하다. 맞춘 알람에 쓸 깨우는 말을 합성해 준다(#301).

```http
POST /v1/ai-actions/201/voice
Authorization: Bearer <accessToken>
Content-Type: application/json

{ "voiceOwnerId": 20, "personaId": null }
```

두 값은 통화를 시작할 때(`POST /v1/ai-calls`)와 같고 모두 선택이다. 알람을 맞춘 대화의 상대에 맞는 값을 보낸다. 고를 것이 없으면 `{}`를 보낸다.

```http
HTTP/1.1 200
Content-Type: audio/mpeg
X-Synthetic-Voice: true
X-Voice-Source: CLONED

<mp3>
```

| 순서 | 음성 | `X-Voice-Source` |
| --- | --- | --- |
| 1 | `voiceOwnerId`가 등록한 음색. 동의했고 이 자녀의 클론을 끄지 않았을 때만 | `CLONED` |
| 2 | `personaId`의 페르소나에 고른 기본 목소리(`voiceKey`) | `DEFAULT` |
| 3 | 답변 읽기(`POST /v1/ai-voice/speech`)의 기본 음성 | `DEFAULT` |

- 문장은 server가 정한다. 회원 언어(한국어, 영어, 일본어)마다 3개가 있고, 같은 알람은 늘 같은 문장이다. 등록한 음색으로 아무 글이나 읽을 수 없게 앱과 AI가 보낸 글은 쓰지 않는다. 알람 이름, 일정, 시각, 엄마나 아빠라는 말도 넣지 않는다.
- mp3(44.1kHz, 128kbps)이고 5~10초쯤을 생각하고 쓴 문장이다. 길이는 음성마다 다르고 server가 재지 않는다. iOS의 알람 소리는 mp3를 그대로 쓰지 못할 수 있다. 앱이 확인하고 필요하면 바꿔서 저장한다.
- server는 음성을 저장하지 않는다. 앱이 알람을 맞출 때 한 번 받아 저장한다. 알람을 지우거나 울린 뒤에는 앱이 파일을 지운다.
- 합성은 길면 60초쯤 걸린다. `expiresAt`(2분) 안에 기본 소리로 알람을 먼저 맞추고, 음성을 받으면 소리를 바꾼다. 결과를 알리기 전에도, `SUCCESS`를 알린 뒤에도 받을 수 있다.
- 합성 음성이다. 앱은 알람 화면이나 알람 목록에 합성 음성임을 표시한다.
- 등록한 음색이면 [음성 클로닝](voice-clone.md)의 하루 합성 횟수에 센다. 답변 읽기, 통화와 같은 한도다. 실패한 요청도 세므로 자동으로 되풀이하지 않는다. 기본 음성은 세지 않는다.

| 상태 | 언제 |
| --- | --- |
| `400` | 본문이 없거나 값의 형식이 틀림 |
| `403` | `voiceOwnerId`가 본인이나 연결된 사람이 아님. 연결을 끊었거나 그 사람이 탈퇴했을 때도 같다 |
| `404` | 울리기 전인 본인의 `SET_ALARM`이 아님. 없거나, 다른 회원의 것이거나, 다른 명령이거나, 폰이 맞추지 못했다고 알렸거나, 되돌렸거나, 이미 울렸거나, 명령한 지 24시간이 지났을 때 모두 같다. 폰 명령이 꺼져 있거나 `personaId`가 본인의 것이 아닐 때도 `404`다 |
| `429` | 등록한 음색의 하루 합성 횟수를 넘음. 기본 음성으로 바꿔 읽지 않는다 |
| `502`, `503`, `504` | AI 서비스 오류나 시간 초과 |

```json
{ "status": 404, "message": "맞춘 알람을 찾을 수 없습니다." }
```

**오류면 앱은 기본 소리로 울린다.** 알람은 그대로 둔다.

#### 저장한 음성 지우기

부모가 동의를 철회하면 등록한 음색으로 만들어 저장한 음성도 지워야 한다. server가 폰의 파일을 지울 수 없고 철회를 알리는 푸시도 없어 앱이 [음색을 쓸 수 있는지 조회](voice-clone.md#3-4-음색을-쓸-수-있는지-조회)로 확인한다.

1. `X-Voice-Source`가 `CLONED`인 음성을 저장하면 바로 `GET /v1/ai-voice/clones/{voiceOwnerId}`를 부르고, 그 `createdAt`을 파일과 함께 저장한다.
2. 앱을 열 때와 앞으로 돌아올 때, 저장한 `CLONED` 음성이 있으면 다시 부른다.
3. `usable`이 `false`이거나, `createdAt`이 저장한 값과 다르거나, `403`이면 파일을 지우고 그 알람을 기본 소리로 바꾼다. 1에서도 같다. 통신 오류와 `5xx`에는 지우지 않고 다음에 다시 확인한다.
4. 로그아웃하거나 탈퇴하면 저장한 음성을 모두 지운다.

철회한 뒤 앱을 열지 않았거나 인터넷이 없으면 지우기 전에 그 목소리로 울릴 수 있다. `DEFAULT` 음성은 확인하지 않아도 된다.

### 통화

통화 티켓에 선택 클레임 `deviceCapabilities`(글자 목록)를 넣는다. `canAct`가 있고 폰 명령이 켜져 있고 앱이 `deviceCapabilities`를 보낸 통화에만 있다. `[]`일 수 있다. AI 서비스는 클레임이 있을 때만 폰 명령을 만든다. 목록에 없는 일도 server로 보내 안내를 받는다.

1. AI 서비스가 `POST /internal/ai-calls/{sid}/actions`를 부른다. 결과의 `device`와 `actionId`는 채팅과 같다.
2. AI 서비스가 앱에 WebSocket 텍스트 메시지를 보낸다. `device`는 바꾸지 않고 그대로 넣는다.

   ```json
   { "type": "device", "actionId": 201, "text": "…", "device": { "kind": "SET_ALARM", "expiresAt": "…", "at": "…" } }
   ```

3. 앱이 실행하고 server에 결과를 알린다. 그다음 AI 서비스에 알렸다고만 보낸다.

   ```json
   { "type": "deviceResult", "actionId": 201 }
   ```

4. AI 서비스가 `GET /internal/ai-calls/{sid}/actions/{actionId}`로 결과를 읽어 말한다. ActionResult 하나이고, 인증과 `401`, `404`는 위의 [통화용 내부 API](#통화용-내부-api)와 같다. 폰에 준 일이 아니면 `404`다.

- 앱이 보낸 `deviceResult`만 보고 했다고 말하지 않는다. `expiresAt`까지 신호가 없으면 AI 서비스가 한 번 물어본다.
- 결과를 기다리는 동안 대화를 멈추지 않는다. 그동안은 `text`처럼 하겠다고만 말한다.
- 통화가 끊긴 뒤에도 폰은 `expiresAt` 전이면 실행하고 server에 알린다.
- 모르는 메시지를 무시하는 옛 앱과 옛 AI 서비스는 그대로 동작한다.

### 채팅의 AI 요청

- server는 plan 요청에 앱이 보낸 `deviceCapabilities`를 넣는다. 클레임과 뜻이 같다. 없으면 AI는 폰 명령을 만들지 않는다.
- `/v1/chat`의 `actionResults`에는 `WAITING_DEVICE`가 올 수 있다. `device`는 넣지 않는다. AI는 하겠다고만 말하고 했다고 하지 않는다. 폰이 성공했다는 글은 앱이 `text`로 보여 준다.

## 기록

- 요청의 결과, 명령, 바꾸기 전후 값을 24시간 둔다. 10분마다 기간이 지난 것을 지운다. 탈퇴하면 바로 지운다.
- 되돌리거나 취소한 일은 명령과 전후 값을 바로 비운다.
- 폰이 실행하는 명령은 끝나면 문자 내용을 바로 비운다. 폰이 할 일(`device`)은 요청의 결과와 채팅 메시지에 저장하지 않는다. 문자를 묻는 글은 다른 결과의 글과 같이 남는다.
- 채팅 메시지의 `actions`에는 결과의 글과 상태만 있다. 메시지와 함께 남고, 대화를 지우거나 탈퇴하면 지운다.
- 로그에는 `kind`, `status`, 걸린 시간만 남긴다. 생활 가이드를 만들지 못하면 기록 ID와 오류 종류만 남긴다. 폰이 알린 결과는 `kind`, `result`, `reason`만 남긴다. 말한 제목과 본문, 문자 내용과 받는 사람은 남기지 않는다.

일정, 할 일, 장보기, 집에 있는 물건, 생활 가이드는 모두 본인만 본다. 말로 바꿔도 가족에게 보이지 않는다. 고정 지출도 같다. 노하우, 가족 레시피, 질문과 답, 소식만 다른 사람에게 보이고, 그래서 늘 먼저 묻는다.

받은 질문의 글은 앞의 30자만 결과와 기록에 둔다. 그 글이 든 `ANSWER_PARENT` 결과로 한 답변과 통화 요약은 AI에 다시 보내지 않는다([ADR 0028](../adr/0028-ask-app-records.md)). 확인을 기다리는 동안에는 물어본 글을 plan의 `pending`으로 보낸다. 그사이 동의를 철회했거나 연결을 끊었으면 `pending`과 다시 준 결과에 질문 대신 "받은 질문에 답을 보낼까요?"를 넣는다. 다시 준 `AMBIGUOUS` 결과에는 `candidates`가 없다.
