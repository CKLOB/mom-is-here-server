# 엄마 안부 전화(수신 화면) 명세

서버와 앱이 맞춰야 하는 안부 전화 설정, 스케줄 발신, VoIP/데이터 푸시 페이로드, 수락·거절·부재중 처리 계약이다 (이슈 #149).

## 1. 설정 및 기본값

- 회원당 하나의 설정(`check_in_call_setting`)을 가진다.
- **기본값은 꺼짐(`enabled = false`)** 이며, 기본 주기는 `DAILY`, 선호 시간대는 `10:00:00 ~ 20:00:00`, 방해 금지 시간과 미루기(`snoozeUntil`)는 `null`이다.
- 검증 규칙:
  - `preferredWindowStart`는 `preferredWindowEnd`보다 빨라야 한다 (`400 Bad Request`).
  - `quietHoursStart`와 `quietHoursEnd`는 둘 다 비어 있거나 둘 다 값이 있어야 하며, 서로 달라야 한다 (`400 Bad Request`). 시작이 끝보다 늦으면 자정을 넘기는 구간(예: `22:00 ~ 07:00`)으로 판단한다.

## 2. 스케줄링 및 발신 규칙

- 스케줄러(`CheckInCallScheduler`)가 매분 활성 회원(`enabled = true`)을 확인한다.
- **무작위 시각**: 회원 ID와 날짜를 시드로 `[preferredWindowStart, preferredWindowEnd)` 구간 안의 분 단위 시각을 하루에 하나 결정한다.
- **주기(`frequency`)**: 직전 안부 전화 기록의 날짜(`scheduledDate`)와의 일수 차가 아래 기준 이상일 때만 대상이 된다.
  - `DAILY`: 1일 이상
  - `EVERY_OTHER_DAY`: 2일 이상
  - `WEEKLY`: 7일 이상
- **방해 금지·미루기 존중**: 현재 시각이 `snoozeUntil` 이전이거나 `quietHoursStart ~ quietHoursEnd` 안이면 발신하지 않는다. 알림 설정(`notification_setting`)의 조용한 시간과 미루기('오늘 그만') 중에도 발신하지 않는다. 선호 시간대가 남아 있으면 끝난 뒤 건다.
- **하루 1회 초과 금지**: DB에 `(member_id, scheduled_date)` 유일 제약을 두어 정기 발신은 어떤 경우에도 하루에 한 번을 넘기지 않는다. QA용 테스트 발신(4-5)만 오늘 기록을 바꿔 다시 건다.
- **수신 가능 기기**: `IOS_VOIP` 또는 `ANDROID` 토큰이 하나도 없는 회원은 발신하지 않는다.
- **미응답(`MISSED`) 및 재시도 정책**:
  - 발신(`REQUESTED`) 후 `CHECK_IN_CALL_RING_TIMEOUT_SECONDS`(기본 `60`초) 동안 수락·거절이 없으면 스케줄러가 `MISSED`로 전환하고, 회원에게 부재중 알림(`AI`, `deepLink` 없음)을 남긴다.
  - **재시도는 하지 않는다.** 거절(`DECLINED`) 또는 부재중(`MISSED`)이 되어도 당일 다시 걸지 않으며, 다음 발신은 설정된 주기에 따른다.
  - `MISSED`가 된 뒤에도 `CHECK_IN_CALL_LATE_ACCEPT_SECONDS`(기본 `300`초) 동안은 수락할 수 있다 (4-4, 이슈 #194). 앱이 꺼진 iOS 기기는 잠금 화면에서 받아도 앱을 열어야 통화를 시작할 수 있기 때문이다.
- **동시 처리**: 수락, 거절, `MISSED` 전환은 기록 행을 잠그고(`SELECT ... FOR UPDATE`) 상태를 확인한다. 먼저 끝난 처리가 남고, 한 안부 전화로 통화가 두 개 열리지 않는다.

## 3. 디바이스 토큰 및 푸시 발송 채널

- `POST /v1/notifications/device-tokens`의 `platform` 값:
  - `ANDROID`: FCM 토큰 (일반 알림 + 안부 전화 high-priority data-only 메시지)
  - `IOS`: FCM 토큰 (일반 알림 전용)
  - `IOS_VOIP`: Apple PushKit VoIP 토큰 (안부 전화 전용, **일반 알림 푸시 대상에서 제외**)
- **iOS (`IOS_VOIP`)**: APNs HTTP/2 (`apns-push-type: voip`, `apns-priority: 10`, `apns-expiration: now + ringTimeoutSeconds`)로 발송한다. 앱은 수신 즉시 CallKit 수신 화면을 표시해야 한다.
- **Android (`ANDROID`)**: FCM `AndroidConfig.Priority.HIGH`의 **data-only** 메시지(notification 블록 없음)로 발송한다. TTL은 `ringTimeoutSeconds`라 그 안에 닿지 못하면 버린다.
- **페이로드** (iOS JSON / Android FCM data 모두 문자열 키-값):

```json
{
  "type": "CHECK_IN_CALL",
  "checkInCallId": "42",
  "callerName": "엄마"
}
```

- 받을 때(`POST` 통화 시작에 `checkInCallId`) 앱이 상대를 고르지 않으면(`MOM`, `cloneId`·`personaId` 없음) 서버가 `callerName`과 같은 상대로 통화를 연다. 활성 클론이면 그 클론의 말투와 등록한 음색을 쓴다.
- `callerName`은 회원이 자녀로 참여한 활성 부모 클론의 호칭(`엄마`/`아빠`, 영어 `Mom`/`Dad`, 일본어 `お母さん`/`お父さん`)을 수신자의 저장된 `language`에 맞춰 우선 사용하고, 없으면 해당 언어의 기본값(`엄마` / `Mom` / `お母さん`)을 사용한다.

## 4. API

모든 엔드포인트는 인증(`Authorization: Bearer <accessToken>`)이 필요하다.

### 4-1. 안부 전화 설정 조회

`GET /v1/check-in-calls/settings`

응답 `200 OK`

```json
{
  "enabled": false,
  "frequency": "DAILY",
  "preferredWindowStart": "10:00:00",
  "preferredWindowEnd": "20:00:00",
  "quietHoursStart": null,
  "quietHoursEnd": null,
  "snoozeUntil": null
}
```

### 4-2. 안부 전화 설정 변경

`PUT /v1/check-in-calls/settings`

요청 본문

```json
{
  "enabled": true,
  "frequency": "EVERY_OTHER_DAY",
  "preferredWindowStart": "10:00:00",
  "preferredWindowEnd": "20:00:00",
  "quietHoursStart": "22:00:00",
  "quietHoursEnd": "07:00:00",
  "snoozeUntil": null
}
```

응답 `200 OK` — 저장된 설정 객체를 반환한다.

### 4-3. 안부 전화 거절

`POST /v1/check-in-calls/{id}/decline`

- 본인 소유가 아니거나 존재하지 않는 `id`면 `404 Not Found`.
- 상태가 `REQUESTED`가 아니면(이미 `ACCEPTED`·`DECLINED`·`MISSED`) `409 Conflict`.

응답 `200 OK`

```json
{
  "id": 42,
  "status": "DECLINED",
  "scheduledAt": "2026-12-21T05:10:00Z",
  "aiCallId": null,
  "respondedAt": "2026-12-21T05:10:12Z"
}
```

### 4-4. 안부 전화 수락 및 AI 통화 시작

기존 `POST /v1/ai-calls` 요청 본문에 선택 필드 `checkInCallId`를 함께 보낸다.

```json
{
  "persona": "MOM",
  "cloneId": null,
  "voiceOwnerId": null,
  "checkInCallId": 42
}
```

- `checkInCallId`가 지정된 경우:
  - 본인 소유가 아니거나 존재하지 않으면 `404 Not Found`.
  - 상태가 `REQUESTED`이거나, `MISSED`가 된 시각(`respondedAt`)부터 `CHECK_IN_CALL_LATE_ACCEPT_SECONDS`(기본 `300`초)까지면 수락한다. 정확히 300초인 시각도 허용한다.
  - 그 밖의 경우(`ACCEPTED`, `DECLINED`, 허용 시간이 지난 `MISSED`)는 `409 Conflict`.
  - 통화 생성·티켓 발급과 같은 트랜잭션에서 `status`를 `ACCEPTED`로 바꾸고 `aiCallId`를 연결한다. 티켓 발급이 실패하면(`503`) 상태 변경도 롤백된다.
  - 티켓에 선택 클레임 `checkIn: true`를 넣어 AI 서비스에 안부 전화임을 알린다. `checkInCallId`가 없으면 클레임을 넣지 않는다 (이슈 #178).

### 4-5. 테스트 발신 (QA용)

`POST /v1/check-in-calls/test`

로그인한 본인에게 지금 바로 안부 전화를 건다. 요청 본문은 없고, 대상 회원을 받지 않는다 (이슈 #194).

- 서버 환경 변수 `CHECK_IN_CALL_TEST_MEMBER_IDS`(쉼표로 구분한 회원 ID)에 있는 회원만 쓸 수 있다. 기본값은 빈 목록이다. 목록에 없으면 `404 Not Found`.
- 켜짐 여부, 선호 시간대, 주기, 방해 금지, 미루기를 보지 않는다.
- `IOS_VOIP` 또는 `ANDROID` 토큰이 없으면 `409 Conflict`이고, `message`로 받을 기기가 없음을 알린다. 오늘 기록은 그대로 둔다.
- 오늘 기록이 울리는 중(`REQUESTED`이고 `CHECK_IN_CALL_RING_TIMEOUT_SECONDS` 안)이면 `409 Conflict`. 같은 순간에 다른 발신이 먼저 저장돼도 `409`다.
- 그 밖의 오늘 기록은 지우고 새 `id`로 만든다. 지운 `id`로 수락·거절하면 `404`다. 지난 날짜의 기록과 다른 회원의 기록은 건드리지 않는다.
- 푸시 채널과 페이로드는 정기 발신과 같다(3절). 테스트 발신도 오늘 기록이므로, 그날 정기 발신은 다시 걸지 않고 주기 계산에도 들어간다.
- `201 Created`는 발송을 시도했다는 뜻이다. FCM·APNs의 발송 실패는 정기 발신과 같이 서버 로그에만 남는다.

응답 `201 Created`

```json
{
  "id": 43,
  "status": "REQUESTED",
  "scheduledAt": "2026-12-21T05:20:00Z",
  "aiCallId": null,
  "respondedAt": null
}
```
