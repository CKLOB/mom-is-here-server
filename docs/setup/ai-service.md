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

- [ ] `AI_SERVICE_TOKEN`과 `CALL_TICKET_SECRET`은 서로 다른 값으로 만든다 (예: `openssl rand -base64 48`).
- [ ] 두 값을 서버와 AI 서비스 시크릿 저장소에 같이 넣는다.
- [ ] `CALL_TICKET_SECRET`이 32바이트보다 짧으면 서버가 시작하지 않는다.
- [ ] `AI_CALL_WS_URL`이 비어 있으면 통화 시작(`POST /v1/ai-calls`)이 503이다. `AI_CALL_MAX_SECONDS`는 AI 서비스와 다르면 서버가 열린 통화를 너무 일찍·늦게 닫는다.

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
