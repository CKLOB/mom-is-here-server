# AI 서비스 연결 준비 계획서

코드 밖에서 사람이 해야 하는 일을 정리한다. 계약은 ai 레포 [ADR 0002](https://github.com/CKLOB/mom-is-here-ai/blob/develop/docs/adr/0002-server-ai-api-contract.md), 서버 작업은 #80.

서버는 AI 서비스(mom-is-here-ai)를 서비스 토큰으로 호출하고, 실시간 통화 티켓을 서명한다. **값이 비어 있으면 AI 서비스를 쓰는 API만 503이고 나머지는 정상이다.**

## 1. 서버 환경 변수

| 변수                 | 값                                                         | 기본값 | 비밀 여부 |
| -------------------- | ---------------------------------------------------------- | ------ | --------- |
| `AI_BASE_URL`        | AI 서비스 주소. 내부망 주소를 쓴다 (예: `http://ai:8000`)  | 없음   |           |
| `AI_SERVICE_TOKEN`   | AI 서비스의 `SERVICE_TOKEN`과 같은 값                      | 없음   | **비밀**  |
| `CALL_TICKET_SECRET` | AI 서비스의 `CALL_TICKET_SECRET`과 같은 값. 32바이트 이상  | 없음   | **비밀**  |
| `AI_CALL_WS_URL`     | 앱이 통화 티켓으로 붙을 AI 서비스 주소 (예: `wss://ai.example.com/v1/calls`). 앱이 닿는 공개 주소다 | 없음 |           |
| `AI_CALL_MAX_SECONDS` | AI 서비스의 `CALL_MAX_SECONDS`와 같은 값(초)             | 1800   |           |
| `AI_CALL_MEMO_ENABLED` | `true`면 통화 요약과 정한 일을 90일 저장한다 (ADR 0023) | false |          |
| `AI_MEMORY_ENABLED` | `true`면 동의한 회원이 말한 생활 사실을 기억한다 (ADR 0025) | false |          |
| `AI_RECORDS_ENABLED` | `true`면 노하우, 고정 지출, 질문, 소식 같은 앱의 기록을 말로 물을 수 있다 (ADR 0028) | false |          |
| `AI_MANUAL_EVENTS_ENABLED` | `true`면 캘린더를 연동하지 않은 회원의 직접 적은 일정도 채팅, 통화, 브리핑에 쓴다 (ADR 0034) | false |          |
| `AI_WEB_SEARCH_ENABLED` | `true`면 채팅과 통화에서 웹을 찾아 답한다 (ADR 0033) | false |          |
| `AI_WEB_SEARCH_DAILY_LIMIT` | 회원 한 명이 하루에 찾는 횟수. 한국 시각 자정에 새로 센다. 통화 하나는 3번으로 센다 | 20 |          |
| `AI_ACTIONS_ENABLED` | `true`면 말로 시킨 일정·할 일·장보기 변경을 실행한다 (ADR 0027) | false |          |
| `AI_DEVICE_ACTIONS_ENABLED` | `true`면 알람, 문자, 전화, 앱 열기, 배달 담기를 폰에 맡긴다 (ADR 0029). `AI_ACTIONS_ENABLED`도 켜야 한다 | false |          |
| `AI_PHONE_CALL_*` | AI가 대신 거는 전화 (ADR 0035). [준비 계획서](ai-phone-call.md)를 따른다 | 꺼짐 | 키는 **비밀** |
| `AI_ACTION_TOKEN` | AI 서비스가 통화 중에 서버의 `/internal/**`을 부를 때 쓰는 값. AI 서비스의 `AI_ACTION_TOKEN`과 같다. 비어 있으면 서버가 항상 401로 거절한다 | 없음 | **비밀** |

- [ ] `AI_SERVICE_TOKEN`과 `CALL_TICKET_SECRET`은 서로 다른 값으로 만든다 (예: `openssl rand -base64 48`).
- [ ] 두 값을 서버와 AI 서비스 시크릿 저장소에 같이 넣는다.
- [ ] `CALL_TICKET_SECRET`이 32바이트보다 짧으면 서버가 시작하지 않는다.
- [ ] `AI_CALL_WS_URL`이 비어 있으면 통화 시작(`POST /v1/ai-calls`)이 503이다. `AI_CALL_MAX_SECONDS`는 AI 서비스와 다르면 서버가 열린 통화를 너무 일찍·늦게 닫는다.

### 통화에서 고를 목소리를 더할 때

설정이 없으면 목록이 비어 있고 통화는 지금처럼 `CALL_MOM_VOICE_ID`·`CALL_DAD_VOICE_ID`로 말한다 (#230, #303).

- [ ] 티켓 `voiceSource`를 읽는 AI 서비스를 먼저 배포한다. 옛 AI 서비스는 고른 기본 목소리에도 "합성 음성" 안내를 한다.
- [ ] 엄마·아빠뿐 아니라 형오빠·누나언니·할머니·할아버지에 어울리는 한국어 음성을 듣고 고른다. 운영 ElevenLabs 계정에서 쓸 수 있는 음성이어야 한다. `eleven_flash_v2_5`로 한국어 합성이 되는지, 통지 기간(notice_period)·요금 배율(rate)을 `GET /v1/shared-voices`로 미리 확인한다.
- [ ] 회원이 등록한 음색은 넣지 않는다. 넣으면 서버가 그 음성을 쓰지 않고 오류 로그를 남긴다.
- [ ] 미리 듣기 파일(한국어 한두 문장, mp3)을 https로 열리는 곳에 올린다. 공급자가 주는 미리 듣기 주소를 써도 된다. 비워 두면 앱에 주소가 `null`로 간다.
- [ ] 목소리 하나마다 `.env`에 아래 값을 넣는다. 번호는 0부터 빠짐없이 이어서 쓴다. `RELATION`은 선택이다.

| 변수 | 값 |
| --- | --- |
| `AI_VOICE_OPTIONS_0_KEY` | 소문자·숫자·`-` 40자 이하 (예: `mom-warm`). 회원이 고른 값으로 저장되므로 쓰기 시작한 뒤에는 바꾸지 않는다 |
| `AI_VOICE_OPTIONS_0_PERSONA` | `MOM` 또는 `DAD` |
| `AI_VOICE_OPTIONS_0_RELATION` | 선택. `MOM`·`DAD`·`OLDER_BROTHER`·`OLDER_SISTER`·`GRANDMA`·`GRANDPA` 중 하나. `PERSONA`와 같은 쪽이어야 한다(`OLDER_BROTHER`·`GRANDPA`는 `DAD`, `OLDER_SISTER`·`GRANDMA`는 `MOM`). 비우면 형오빠·누나언니·할머니·할아버지로 나누지 않고 지금처럼 `PERSONA`로만 고른다 |
| `AI_VOICE_OPTIONS_0_NAME` | 앱에 보여 줄 이름 |
| `AI_VOICE_OPTIONS_0_VOICEID` | ElevenLabs 음성 ID |
| `AI_VOICE_OPTIONS_0_PREVIEWURL` | 미리 듣기 주소 (`https://`) |

- [ ] 값이 빠졌거나 형식이 틀렸거나 `KEY`가 겹치거나 `RELATION`이 `PERSONA`와 안 맞으면 서버가 시작하지 않는다. 시작 로그를 확인한다.
- [ ] 목소리를 빼면 그 목소리를 고른 회원은 기본 음성으로 통화한다. 저장한 값은 지우지 않아 다시 넣으면 돌아온다.
- [ ] `GET /v1/ai-voice/defaults`는 `relationLabel`에 맞는 `RELATION`을 가진 목소리를 먼저 주고, 그렇게 나눠 둔 목소리가 없으면 지금처럼 `PERSONA`로만 거른다.

### 통화 요약 저장을 켜기 전에

- [ ] `GET /v1/call-summaries/{sid}`가 있는 AI 서비스를 먼저 배포한다. 없으면 통화는 그대로 되고 요약만 남지 않는다.
- [ ] `familyItemIds`를 보내는 AI 서비스(mom-is-here-ai#213)를 배포한다. 없으면 통화와 요약 목록은 그대로 되고, 그 요약을 다음 채팅과 통화에 쓰지 않는다.
- [ ] 앱의 통화 안내와 음성 데이터 화면, 스토어의 데이터 수집 항목, 개인정보처리방침에 통화 요약 90일 저장을 적는다.
- [ ] 앱에 요약 보기와 삭제를 넣는다.
- [ ] `AI_CALL_MEMO_ENABLED=true`로 바꾸고 서버를 다시 띄운다.

### 오래 기억하기를 켜기 전에

- [ ] `remember`를 받는 AI 서비스(mom-is-here-ai#189)를 먼저 배포한다. 없으면 대화는 그대로 되고 기억만 남지 않는다.
- [ ] 앱에 `AI_MEMORY` 동의 화면을 넣는다. 저장하는 다섯 종류, 알레르기로 말한 음식도 이름을 저장한다는 것, 보관 기간(지우거나 끄거나 탈퇴할 때까지), 거부해도 다른 기능을 쓸 수 있다는 것을 적는다.
- [ ] 앱에 기억 목록과 삭제, 전체 삭제, 끄기를 넣는다.
- [ ] 개인정보처리방침과 스토어의 데이터 수집 항목을 고친다. 알레르기 음식 이름을 민감정보로 볼지 법률 검토를 받는다.
- [ ] 통화에서도 기억하려면 통화 요약 저장을 먼저 켠다.
- [ ] `AI_MEMORY_ENABLED=true`로 바꾸고 서버를 다시 띄운다.

### 앱의 기록 물어보기를 켜기 전에

- [ ] `lifeContext.lookup.records`를 읽는 AI 서비스를 먼저 배포한다. 옛 AI 서비스는 이 값을 무시해, 기록을 물으면 전처럼 모르겠다고 답한다.
- [ ] 통화에서도 답하려면 티켓의 `canLookup`을 읽고 `POST /internal/ai-calls/{callId}/lookup`을 부르는 AI 서비스를 배포하고, 두 서비스에 `AI_ACTION_TOKEN`을 넣는다. 없으면 채팅에서만 답한다.
- [ ] 개인정보처리방침, 앱의 안내, 스토어의 데이터 수집 항목에 AI로 보내는 기록을 적는다. 항목은 [명세 4절](../spec/ai-conversation-list.md#앱의-기록-물어보기)의 표에 있다. 다른 회원이 쓴 글(저장한 노하우, 답변, 질문, 소식)도 나간다는 것을 적는다.
- [ ] 밖에서 `POST /internal/ai-calls/1/lookup`을 부르면 404인지 확인한다.
- [ ] `AI_RECORDS_ENABLED=true`로 바꾸고 서버를 다시 띄운다.

### 연동하지 않은 회원의 직접 적은 일정을 켜기 전에

- [ ] 개인정보처리방침, 앱의 안내, 스토어의 데이터 수집 항목에서 "캘린더 연동에 동의한 경우만" 일정을 보낸다는 말을 고친다. 연동과 동의가 없어도 앱에 직접 적은 일정의 제목과 시각이 AI로 간다.
- [ ] `AI_MANUAL_EVENTS_ENABLED=true`로 바꾸고 서버를 다시 띄운다. AI 서비스는 바꿀 것이 없다.

### 웹에서 찾아 답하기를 켜기 전에

- [ ] `canSearch`를 읽는 AI 서비스(mom-is-here-ai#251)를 먼저 배포하고 AI 서비스에 `WEB_SEARCH=true`를 넣는다. 운영은 `.ai-hub.env`에 넣는다. 옛 AI 서비스는 이 값을 무시하고 지금처럼 답한다.
- [ ] 개인정보처리방침, 앱의 안내, 스토어의 데이터 수집 항목에 찾을 말이 밖의 검색 서비스로 나간다는 것을 적는다. 회원 설정의 기본이 켜짐이라 켜기 전에 올려야 한다.
- [ ] 앱에 "웹에서 찾아보기" 설정을 넣는다. [명세](../spec/ai-web-search.md#회원-설정)
- [ ] `AI_WEB_SEARCH_ENABLED=true`로 바꾸고 서버를 다시 띄운다.
- [ ] 문제가 있으면 이 값을 끈다. 켠 뒤에 `WEB` 출처를 모르는 옛 서버로 되돌리면 그 출처가 있는 대화를 읽지 못한다.

### 말로 시킨 일을 켜기 전에

- [ ] `AI_ACTION_TOKEN`을 새로 만든다(예: `openssl rand -hex 32`). `AI_SERVICE_TOKEN`, `CALL_TICKET_SECRET`과 다른 값을 쓴다.
- [ ] 서버와 AI 서비스에 같은 값을 넣는다. 운영은 `.env` 한 곳에 넣으면 compose가 둘 다에 넘긴다.
- [ ] AI 서비스에 `SERVER_BASE_URL`(내부망의 서버 주소)을 넣는다. 운영은 `docker-compose.prod.yml`이 `http://app:8080`으로 넣는다.
- [ ] AI 서비스에 `POST /v1/actions/plan`이 있는 버전을 먼저 배포한다. 없으면 채팅은 지금처럼 답만 한다.
- [ ] 앱에 결과 표시, 되돌리기, 확인, 취소를 넣는다. 되돌린 뒤에는 목록을 다시 불러온다. 응답 모양은 [명세](../spec/ai-action.md#채팅)에 있다.
- [ ] 밖에서 `POST /internal/ai-calls/1/actions`를 부르면 404인지 확인한다.
- [ ] `AI_ACTIONS_ENABLED=true`로 바꾸고 서버를 다시 띄운다.

### 폰이 실행하는 명령을 켜기 전에

- [ ] 말로 시킨 일을 먼저 켠다.
- [ ] `deviceCapabilities`를 읽는 AI 서비스(mom-is-here-ai#238)를 먼저 배포한다. 옛 AI 서비스는 이 값을 무시해 폰 명령을 만들지 않는다.
- [ ] 앱이 `device`를 실행하고 `POST /v1/ai-actions/{actionId}/device-result`로 결과를 알리는 버전을 배포한다. 알리지 않으면 했어도 확인하지 못했다고 보인다.
- [ ] 통화에서도 깨워줄지 물으려면 티켓의 `wakeUpProposal`을 읽는 AI 서비스를 배포한다. 없으면 알림과 앱의 버튼으로만 답한다. [명세](../spec/wake-up-proposal.md#통화)
- [ ] 개인정보처리방침과 앱의 안내에 문자 내용과 받는 사람의 이름이 서버와 AI로 간다는 것을 적는다. 전화번호는 가지 않는다.
- [ ] `AI_DEVICE_ACTIONS_ENABLED=true`로 바꾸고 서버를 다시 띄운다.

## 2. 서비스 토큰 교체 (무중단)

AI 서비스는 `SERVICE_TOKEN`과 `SERVICE_TOKEN_PREVIOUS`를 함께 받는다.

- [ ] AI 서비스: 새 값을 `SERVICE_TOKEN`, 옛 값을 `SERVICE_TOKEN_PREVIOUS`로 넣고 배포한다.
- [ ] 서버: `AI_SERVICE_TOKEN`을 새 값으로 바꾸고 배포한다.
- [ ] AI 서비스: `SERVICE_TOKEN_PREVIOUS`를 지운다.

`CALL_TICKET_SECRET`은 직전 키를 받지 않는다. 바꾸면 그 순간 발급된 티켓(최대 60초)이 실패한다.

## 3. 계약 버전 올리기

서버는 ai `openapi.json`을 `src/main/openapi/ai-openapi.json`에 고정해 빌드 때 클라이언트를 만든다. 고정한 커밋은 `build.gradle.kts`의 `openApiGenerate` 위 주석에 있다.

- [ ] ai 레포의 원하는 커밋에서 `openapi.json`을 복사해 `src/main/openapi/ai-openapi.json`을 바꾼다.
- [ ] `build.gradle.kts` 주석의 커밋을 고친다.
- [ ] `./gradlew build`로 컴파일 오류(계약 변경)를 확인한다.
