# 0009. AI 엄빠 통화: OpenAI Realtime API에 앱이 WebRTC로 직접 연결

- 상태: Superseded by [0015](0015-server-ai-role-split.md)
- 날짜: 2026-12-09

## Context

AI-06 AI 엄빠 통화는 앱 안에서 전화처럼 실시간 양방향 음성 대화를 한다
([04-ai-eomppa.md](../plan/04-ai-eomppa.md) AI-06, [08-screens.md](../plan/08-screens.md) 03). 요구 사항은 다음과 같다.

- 발화 중단(barge-in): 사용자가 말하면 AI가 말을 멈춘다.
- 통화 중 작업 등록은 사용자 확인 뒤에만 저장한다.
- 통화 녹음·보관은 기본 비활성화다([08-screens.md](../plan/08-screens.md) 04).
- 통화를 시작할 때 AI 통화임을 안내한다. 응답 지연을 잴 수 있어야 한다.

ADR 0008 (음성 공급자)은 OpenAI 오디오 API를 음성 공급자로 정했다. 그리고 #20이 다음 두 방식 중 하나를 고르도록 미결 질문으로 남겼다.

1. OpenAI Realtime API: 음성 입력·출력과 대화를 한 모델이 실시간으로 처리한다.
2. 스트리밍 STT → Claude(ADR 0007, LLM 공급자) → TTS 파이프라인.

## Decision

방식 1을 고른다. 앱이 OpenAI Realtime API에 WebRTC로 직접 연결한다. 서버는 음성을 중계하지 않는다.

- 통화 시작(`POST /v1/ai-calls`): 서버가 `POST /v1/realtime/client_secrets`로 임시 키(`ek_...`)를 만든다. 세션 설정은 서버가
  임시 키 요청에 넣는다. 앱은 세션 설정을 정하지 않는다. 서버의 `OPENAI_API_KEY`는 앱에 주지 않는다.
  임시 키는 60초 뒤 만료된다. 연결된 세션은 키가 만료돼도 이어진다.
- 앱은 임시 키를 Bearer 토큰으로 `POST {baseUrl}/v1/realtime/calls`에 SDP offer를 보내 연결한다. 연결 직후
  `response.create`를 보내 AI가 시작 안내를 먼저 말하게 한다. 같은 안내 문구를 응답의 `notice`로 주고, 앱이 통화 화면에 표시한다.
- 발화 중단: `audio.input.turn_detection`을 `semantic_vad`로 설정하고 `interrupt_response: true`, `create_response: true`를 켠다.
  공급자가 사용자 발화를 감지하면 AI 응답을 끊는다. WebRTC 연결에서는 재생하지 않은 음성의 잘라내기도 공급자가 처리한다.
- 작업 등록: 세션에 `propose_task` 함수 도구(이름, 분류, 주기)를 연다. AI가 도구를 부르면 앱이 확인 화면을 띄운다.
  사용자가 확인하면 앱이 `POST /v1/ai-calls/{callId}/tasks`를 부르고, 서버는 루틴(`RoutineService.createRoutine`)으로 저장한다.
  확인 전에는 서버에 아무것도 저장하지 않는다.
- 녹음 비활성: 입력 전사(`audio.input.transcription`)와 트레이스(`tracing`)를 켜지 않는다. 서버는 음성과 대화 내용을 저장하지 않는다.
  통화 녹음 기능은 V1에 없다.
- 응답 지연 측정: 앱이 턴마다 사용자 발화 끝(`input_audio_buffer.speech_stopped`)부터 AI 첫 음성(`output_audio_buffer.started`)까지
  시간을 잰다. 통화 종료(`POST /v1/ai-calls/{callId}/end`) 때 그 값 목록과 발화 중단 횟수를 보낸다. 서버는 평균, p95, 최댓값을
  `ai_call` 표에 저장하고 로그에 남긴다. 서버는 임시 키 생성에 걸린 시간(`setup_latency_ms`)도 직접 잰다.
- 모델과 음성: 기본 모델은 `gpt-realtime-2.1`이다. AI 엄마는 `marin`, AI 아빠는 `cedar` 음성을 쓴다(공급자가 품질이 가장 좋다고 권하는 두 음성).
  `OPENAI_REALTIME_MODEL`, `OPENAI_REALTIME_MOM_VOICE`, `OPENAI_REALTIME_DAD_VOICE` 환경 변수로 바꾼다.
- 말투: 사용자의 안내 스타일(#31, `AiStyleService.getPromptInstruction`)을 세션 지시문에 넣는다.
- 연동: 기존 `OpenAiSpeechClient`의 Spring `RestClient`로 HTTP를 부른다. 새 의존성이 없다. 키가 없으면 통화 시작이 503으로 응답하고 앱은 정상으로 뜬다.

### 검토한 대안

| 항목 | A. Realtime API + 앱 WebRTC 직접 연결(선택) | B. Realtime API + 서버 WebSocket 중계 | C. STT → Claude → TTS 서버 파이프라인 |
|---|---|---|---|
| 대화 모델 | OpenAI Realtime 모델 | OpenAI Realtime 모델 | Claude(ADR 0007) |
| 응답 지연 | 가장 짧다. 음성이 앱과 공급자 사이만 오간다 | 서버를 한 번 더 거친다 | 전사, LLM, 합성을 차례로 기다린다. Claude 비스트리밍 호출은 수 초 이상 걸린다 |
| 발화 중단 | 공급자 VAD가 처리한다 | 공급자 VAD가 처리하고 서버가 이벤트를 중계한다 | 서버가 VAD, 합성 취소, 재생 위치 추적을 직접 만든다 |
| 서버 구현 | 임시 키 발급, 세션 기록, 작업 등록 API | 통화마다 WebSocket 두 개를 유지하는 중계 서버. `spring-boot-starter-websocket`과 음성 프레임 처리 | WebSocket, 스트리밍 STT·TTS 클라이언트, 문장 단위 분할, 취소 처리 |
| 서버 부하 | 거의 없다 | 통화 수만큼 연결과 대역폭 | 통화 수만큼 연결, 대역폭, 공급자 호출 |
| 녹음 위험 | 서버에 음성이 오지 않는다 | 서버가 음성을 받는다 | 서버가 음성을 받는다 |

- B를 버린 이유: A와 같은 모델을 쓰면서 지연, 부하, 구현량만 늘어난다. 서버가 대화 내용을 봐야 할 요구가 없다.
- C를 버린 이유: 대화 모델이 Claude로 통일되는 장점이 있다. 하지만 전화처럼 자연스러운 응답 지연과 발화 중단을 맞추기 어렵고 서버 구현이 가장 크다.

### ADR 0007 (LLM 공급자)과의 관계

통화의 대화는 Claude가 아니라 OpenAI Realtime 모델이 맡는다. 텍스트·음성 질문(AI-01, AI-04)은 계속 Claude가 맡는다.
ADR 0007을 대체하지 않는다. 실시간 음성 대화에 한해 예외를 둔다.

## Consequences

- 쉬워지는 것: 서버는 음성 스트림을 다루지 않는다. 통화 수가 늘어도 서버 부하가 거의 늘지 않는다.
- 어려워지는 것: 통화 답변은 공통 생활 지식 근거 검색(AI-01)과 출처 표시를 쓰지 않는다. 같은 질문도 채팅과 통화의 답이 다를 수 있다.
  근거가 필요하면 Realtime 함수 도구로 지식 검색을 여는 안을 따로 정한다.
- 어려워지는 것: 응답 지연은 앱이 잰 값을 믿는다. 서버가 검증할 수 있는 것은 값 범위(0~60000ms)뿐이다.
- 어려워지는 것: 앱이 종료 API를 부르지 않으면 `ended_at`이 비어 있는 통화 기록이 남는다. 통화 시간 제한이나 정리 작업이 필요하면 따로 만든다.
- 서버는 앱이 연결한 뒤의 사용량을 직접 제한할 수 없다. 통화 시작 API의 호출 빈도 제한이 필요하면 따로 만든다.
- 확인 필요: Realtime API의 공급자 쪽 데이터 보관 조건을 공식 페이지에서 확인하지 못했다. 개인정보 처리 방침에 반영하기 전에 확인한다.
- 확인 필요: 한국어 음성 품질과 `semantic_vad`의 한국어 발화 끝 감지 품질을 실제 통화로 확인한다. 부족하면 `server_vad`로 바꾼다.
- 확인 필요: 공급자 가이드는 새 실시간 음성 제품(GPT-Live, `/v1/live/sessions`)을 함께 안내한다. 이 ADR은 Realtime API를 쓴다.
  옮길 때는 새 ADR을 쓴다.
- 부모 클론 음색(AI-03)을 통화에 쓰는 것은 이 ADR 범위가 아니다. 지금은 기본 합성 음성만 쓴다.
