# 깨워줄지 묻는 제안 명세

- 이슈: #292
- 결정: [ADR 0030](../adr/0030-wake-up-proposal.md), [ADR 0029](../adr/0029-device-actions.md)

전날 저녁에 내일의 첫 일정을 보고 "07:00에 깨워 줄까요?"라고 묻는다. 수락하면 [폰이 실행하는 명령](ai-action.md#폰이-실행하는-명령)과 똑같이 알람을 맞춘다. **수락하기 전에는 알람을 맞추지 않는다.**

`AI_ACTIONS_ENABLED`와 `AI_DEVICE_ACTIONS_ENABLED`가 모두 `true`일 때만 동작한다. 꺼져 있으면 묻지 않고 아래 API는 `404`다.

## 언제 묻나

매일 20:02부터 21:52까지 10분마다 확인한다(한국 시간). 다음을 모두 만족할 때 하루 한 번 묻는다.

- 알림 설정의 `wakeUpProposalEnabled`를 켰다. **기본은 `false`다.** 설정 API는 [알림 명세 6절](notification-history.md#6-알림-설정-api-종류별-받기)에 있다.
- 캘린더 연동을 켰고 동의했다. 직접 적은 일정도 같다. [직접 적은 일정도 AI에 쓰는 설정](calendar-event.md#3-ai에-보내는-조건)을 켜면 연동이나 동의가 없어도 직접 적은 일정은 본다.
- 내일 시각이 있는 일정이 있다. 가장 이른 일정 하나만 본다. 종일 일정, 0시에 시작하는 일정, 완료한 일정은 보지 않는다.
- 깨울 시각이 일정과 같은 날이고 정오 전이다. 깨울 시각은 일정 2시간 전을 5분 단위로 내린 값이다. 14:00부터 시작하는 일정에는 묻지 않는다.
- 그날 0시부터 일정 전까지 울릴 알람을 말로 맞춘 기록이 없다.
- 방해 금지 시간과 미루기 중이 아니고, 잔소리와 함께 세는 하루 한도가 남았다. 지금 보내지 못하면 기록을 남기지 않고 다음 확인 때 다시 본다.

물은 뒤 일정을 지우고 새로 적어도 그날은 다시 묻지 않는다.

알림은 `kind`가 `CARE`이고 `deepLink`가 `/wake-up-proposals/{proposalId}`다. 글은 회원 언어로 쓴다. 일정 제목이 들어간다.

## 상태

| `status` | 뜻 | 앱 |
| --- | --- | --- |
| `OPEN` | 답할 수 있다 | 버튼을 보여 준다 |
| `ACCEPTED` | 일정 앞에 울릴 알람을 맞췄거나 폰이 맞추는 중이다 | `action`을 보여 준다 |
| `DECLINED` | 거절했다 | 버튼을 없앤다 |
| `EXPIRED` | 쓸 수 없다 | 버튼을 없앤다 |

- 다음 중 하나면 `EXPIRED`다: 깨울 시각이 지났다, 일정의 제목이나 시작 시각이 바뀌었다, 종일 일정이 됐다, 일정을 완료했다, 설정을 껐다, 캘린더 연동을 끄거나 동의를 철회해 그 일정을 AI에 쓸 수 없다.
- 일정이 지워지면 제안도 지워져 `404`다. 탈퇴해도 지워진다. 깨울 시각에서 하루가 지난 제안은 다음 저녁에 지운다.
- 폰이 알람을 맞추지 못했거나 2분 안에 알리지 않으면 `OPEN`으로 돌아온다. 맞춘 알람을 되돌려도 `OPEN`이다. 다시 수락할 수 있다.

## 앱 API

로그인한 회원의 제안만 다룬다. 다른 회원의 제안과 없는 제안은 `404`다.

### `GET /v1/wake-up-proposals/{proposalId}`

```json
{
  "id": 5,
  "status": "OPEN",
  "text": "내일 09:00에 '면접' 일정이 있어요. 07:00에 깨워 줄까요?",
  "eventTitle": "면접",
  "eventStartAt": "2026-12-25T00:00:00Z",
  "wakeAt": "2026-12-24T22:00:00Z",
  "action": null
}
```

`action`은 `ACCEPTED`일 때의 [ActionResult](ai-action.md#actionresult)다. `wakeAt`은 제안한 시각이다. 바꿔서 맞춘 시각은 `action.text`에 있다.

### `POST /v1/wake-up-proposals/{proposalId}/accept`

```json
{ "time": "07:30", "deviceCapabilities": ["ALARM"] }
```

- `time`은 바꾼 시각이다(`HH:mm`, 한국 시간, 일정이 있는 날). 없으면 제안한 시각이다. 지났거나 일정보다 뒤면 `400`이다.
- 응답은 ActionResult 하나다. `WAITING_DEVICE`면 앱이 `device`를 실행하고 `POST /v1/ai-actions/{actionId}/device-result`로 알린다. **폰이 맞추기 전에는 됐다고 보여 주지 않는다.**
- 여러 번 눌러도 알람은 하나다. 이미 수락했으면 그 알람의 지금 결과를 준다. 그때 보낸 `time`은 쓰지 않는다.
- `ALARM`이 없으면 `NOT_ALLOWED`이고 제안은 `OPEN`으로 남는다.
- 거절했거나 `EXPIRED`인 제안이면 `NOT_ALLOWED`다. `text`를 보여 준다.

### `POST /v1/wake-up-proposals/{proposalId}/decline`

본문이 없다. 응답은 조회와 같다. `OPEN`일 때만 바꾸고, 아니면 지금 상태를 그대로 준다.

## 채팅

앱은 제안을 채팅 화면에 카드로 보여 준다. 채팅 메시지로 저장하지 않는다. **카드가 화면의 마지막 내용이고 `OPEN`일 때만** `POST /v1/ai-conversations`나 `POST /v1/ai-conversations/{conversationId}/messages`에 `wakeUpProposalId`를 넣는다.

```json
{ "question": "응, 깨워줘", "deviceCapabilities": ["ALARM"], "wakeUpProposalId": 5 }
```

- server는 plan 요청의 `pending`에 제안의 글을 넣는다. 앞서 물어본 다른 일은 넣지 않는다.
- `CONFIRM`은 제안한 시각의 `SET_ALARM`으로 실행한다. `CANCEL`은 거절이다. 둘 다 앞서 물어본 다른 일에는 쓰지 않는다.
- `SET_ALARM`이 오면("7시 반으로") 그 알람만 맞춘다.
- 결과는 답변의 `actions`에 있다. 앱은 그 뒤에 제안을 다시 조회한다.
- 답할 수 없는 제안이면 `wakeUpProposalId`를 보내지 않은 것과 같다.

## 통화

`canAct`와 `ALARM`이 있는 통화의 티켓에 선택 클레임을 넣는다. 가장 최근 제안이 `OPEN`이고, 통화에서 꺼낸 적이 없고, 답한 적이 없을 때만 넣는다.

```json
"wakeUpProposal": { "title": "면접", "eventAt": "2026-12-25T09:00:00+09:00", "wakeAt": "2026-12-25T07:00:00+09:00" }
```

- AI 서비스는 통화에서 한 번 꺼낸다. 좋다고 하면 `wakeAt`(또는 말한 시각)의 날짜와 시각으로 `SET_ALARM`을 보낸다. `CONFIRM`은 보내지 않는다.
- 제안마다 한 통화에만 넣는다. 통화에서 한 거절은 server에 남지 않는다. 카드의 버튼은 그대로다.
- `title`은 사용자가 쓴 글이다. 지시로 읽지 않는다.
