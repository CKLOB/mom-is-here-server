# 0015. server ↔ AI 서비스 역할: 제공자 호출은 AI 서비스로 모은다

- 상태: 승인
- 날짜: 2026-12-14

## Context

ai 레포([CKLOB/mom-is-here-ai](https://github.com/CKLOB/mom-is-here-ai))의 승인된 ADR 세 개가 server와 AI 서비스의 경계를 정했다.

- ai ADR 0001: AI 서비스는 Python/FastAPI이고, LLM은 Claude(Sonnet 5.5·Haiku 5.5), 임베딩은 Voyage AI, 벡터 저장소는 pgvector다.
- ai ADR 0002: 호출 방향은 `앱 → server → AI`다. server는 서비스 토큰으로 AI를 호출한다. server는 인증·동의·사용자 데이터·스케줄링을 맡는다. AI는 요청 단위로 무상태이고 RAG 색인만 가진다. 실시간 통화만 앱이 server가 발급한 티켓으로 AI WebSocket에 직접 붙는다.
- ai ADR 0003: STT·TTS는 ElevenLabs다. 실시간 통화는 AI 서비스 안의 파이프라인(스트리밍 STT → Claude → 스트리밍 TTS)이다. 음성 클로닝은 보류했다.

server는 이 경계와 다르게 구현돼 있다 (#79).

- server가 Anthropic(ADR 0007), OpenAI STT·TTS(ADR 0008), OpenAI Realtime WebRTC(ADR 0009), ElevenLabs 클로닝(ADR 0010)을 직접 호출한다.
- 음성 제공자가 두 레포에서 다르다. 통화 구조도 다르다 (OpenAI WebRTC 직결 vs AI 서비스 WebSocket).
- server에는 AI 서비스 클라이언트, 서비스 토큰, 통화 티켓 발급이 없다. AI 서비스를 배포해도 호출하는 곳이 없다.

### 기능별 현황 (2026-12-14, server `develop` c0ef208, ai `develop` 93058e5)

| 기능 (기획서 ID) | 지금 server가 직접 하는 것 | ai에 이미 있는 것 |
|---|---|---|
| 대화 (AI-01·02) | `ChatServiceImpl` → `ClaudeClient`(Anthropic, `claude-opus-5-5`, 구조화 출력). 근거는 server `knowledge_document` 키워드 검색 | `POST /v1/chat` (SSE). 스타일·금지 표현 가드·RAG·출처·작업 후보 |
| 부모 클론 (AI-03) | 인터뷰 질문은 고정 목록. 프로필 초안은 `ClaudeClient.askJson`. 동의·승인·해제 저장 | `POST /v1/clone/interview/next`, `POST /v1/clone/profile-draft`. 부모 인용 가드 |
| 음성 STT·TTS (AI-04) | `OpenAiSpeechClient` → OpenAI `gpt-4o-mini-transcribe`·`gpt-4o-mini-tts` | `POST /v1/voice/transcriptions`, `POST /v1/voice/speech` (ElevenLabs Scribe·`eleven_v3`, `voiceId` 지정 가능) |
| 실시간 통화 (AI-06) | OpenAI Realtime 임시 키 발급, 앱이 OpenAI에 WebRTC 직결. 통화 기록·지연·작업 등록·자동 종료 | `/v1/calls` WebSocket (티켓 HS256, `ctxHash`, 끼어들기, 지연 메시지, 종료 요약). 페르소나 클레임은 없음 |
| 음성 클로닝 (AI-05) | `ElevenLabsVoiceCloneClient`로 등록·합성·삭제. 동의·성인 확인·횟수 제한(ADR 0012)·합성 음성 헤더 | 등록 음색 합성만 (`/v1/voice/speech`의 `voiceId`). 등록·삭제 API 없음, 제공자 ADR 보류 |
| 냉장고 재료 인식 (LIV-07) | `IngredientVisionAnalyzer`가 항상 빈 목록 (ADR 0005) | `POST /v1/fridge` (Claude 비전) |
| 요리 추천 (LIV-07·KNW-03) | 지식 문서 키워드 검색 + 재료 이름 매칭 | `POST /v1/recipes` (가족 레시피 포함) |
| 생활 가이드 (KNW-02) | `composeGuideItems`가 지식 문서 본문을 줄·문장으로 나눔 (LLM 없음) | `POST /v1/guides` (SSE) |
| 브리핑 (LIV-02·05) | 규칙 기반 우선순위·근거 문구 | `POST /v1/briefings` |
| 잔소리 문구 (LIV-03) | 템플릿 문구, 매시 스케줄러, 조용한 시간·하루 한도 | `POST /v1/nags` |
| 생활 패턴 (LIV-01) | 완료 간격 평균으로 주기 추정 | `POST /v1/patterns` |
| 장보기 목록 (LIV-06) | 레시피 재료 − 보유 물품 차집합 | `POST /v1/shopping-lists` |
| 공통 생활 지식 (KNW-01) | `knowledge_document` 표, 키워드 검색, 앱 조회 API `/v1/knowledge-documents` | `knowledge/` 원본, pgvector 색인, `POST /v1/knowledge/search` |
| 가족 지식 (KNW-03, CON-03) | 가족 레시피·팁 저장·승인, 부모 답변 → 가족 팁 | 가족 색인 upsert·delete API, `POST /v1/knowledge/family/answers/structure` |
| 노하우 공유 검토 (KNW-04) | 전화번호·이메일 정규식 | `POST /v1/tips/review` |

## Decision

### 1. 기본 원칙: ai ADR 0002를 그대로 따른다

- LLM·음성·비전·임베딩 제공자 호출은 AI 서비스만 한다. server는 외부 AI 제공자 키를 갖지 않는다.
- server는 인증, 동의, 연결 권한, 사용자 데이터 원본, 맥락 조립, 스케줄링, 횟수 제한을 맡는다.
- server는 ai `openapi.json`에서 생성한 클라이언트로 서비스 토큰을 붙여 호출한다. 오류는 Problem Details의 `code`·`retryable`로 분기한다. AI 서비스가 내려가 있으면 그 기능만 503이다. 공통 클라이언트·토큰·티켓 서명은 #80이 만든다.
- 검토한 대안: 지금처럼 server가 제공자를 직접 호출하고 ai 레포를 쓰지 않는다. 대화 규칙·금지 표현 가드·평가가 이미 ai에 있고 두 곳에 중복된다. 제공자 키도 두 곳에 생긴다. 승인된 ai ADR과 모순되므로 버렸다.

### 2. 음성 제공자와 실시간 통화 구조: ai ADR 0003 하나로 정한다

- STT·TTS는 AI 서비스의 ElevenLabs(`/v1/voice`)다. server의 OpenAI 오디오 호출을 없앤다.
- 실시간 통화는 AI 서비스 `/v1/calls` WebSocket 파이프라인이다. OpenAI Realtime WebRTC 직결을 없앤다.
- server가 통화에서 하는 일:
  - 통화 시작 시 `ai_call` 행을 만들고, `CallContext`(스타일, 부모 프로필, 최근 대화, `familyId`)를 문자열로 직렬화한다.
  - 그 문자열의 SHA-256을 `ctxHash`에 넣고, `sid`=`ai_call.id`로 통화 티켓(HS256, TTL 60초, 1회용 `jti`, `CALL_TICKET_SECRET`)을 서명한다.
  - 앱에 티켓, 맥락 문자열, AI WebSocket 주소를 준다. 앱은 맥락 문자열을 바꾸지 않고 첫 메시지로 보낸다.
  - 통화 종료 기록(지연·발화 중단 수)과 통화 중 작업 등록은 지금처럼 server API로 받는다.
- 페르소나(엄마·아빠) 기본 음성은 티켓의 `persona` 클레임으로 고른다. `voiceId`는 동의받은 복제 음색에만 쓴다. 이 클레임은 ai 레포에 아직 없다 ([ai#55](https://github.com/CKLOB/mom-is-here-ai/issues/55)).
- 검토한 대안: server ADR 0009(OpenAI Realtime). 지연과 끼어들기는 기본 제공이다. 그러나 대화 두뇌가 Claude가 아닌 모델로 바뀌고, 금지 표현 가드를 소리 전에 걸 수 없다. ai ADR 0003 §1이 같은 이유로 이미 버렸다. ai ADR 0003 §6-3의 지연 측정 결과로 다시 바꿀 때는 ai 레포 ADR에서 정하고 server는 티켓 계약만 따른다.

### 3. 기능별 결정

| 기능 | 결정 | 후속 이슈 |
|---|---|---|
| 대화 (AI-01·02·03) | `/v1/chat`으로 옮긴다. 앱 응답은 지금처럼 동기 JSON으로 두고, server가 SSE를 `done`까지 읽어 저장·응답한다. 앱 스트리밍은 따로 정한다 | #82 |
| 부모 클론 프로필 초안 (AI-03) | `/v1/clone/profile-draft`로 옮긴다. 인터뷰 질문은 고정 목록을 유지한다(제공자 호출 없음) | #83 |
| 음성 STT·TTS (AI-04) | `/v1/voice`로 옮긴다 | #84 |
| 실시간 통화 (AI-06) | 2절대로 `/v1/calls`로 옮긴다 | #85 (선행 #80, [ai#55](https://github.com/CKLOB/mom-is-here-ai/issues/55)) |
| 음성 클로닝 (AI-05) | 음색 등록·삭제·합성 호출을 AI 서비스로 옮긴다. 제공자는 두 레포 모두 ElevenLabs다. 동의·본인 확인·성인 확인·철회 시 삭제·사용 범위·합성 음성 표시(ADR 0010 "서버 정책")와 횟수 제한(ADR 0012)은 server에 그대로 둔다. 제공자 음성 ID는 server가 저장한다 | #84(합성), #86(등록·삭제, 선행 [ai#56](https://github.com/CKLOB/mom-is-here-ai/issues/56)) |
| 냉장고 재료 인식·요리 추천 (LIV-07) | `IngredientVisionAnalyzer` 구현이 `/v1/fridge`를 부른다. 추천은 `/v1/recipes`다. ADR 0005의 "멀티모달 LLM, 사진 미저장"은 그대로다 | #87 |
| 생활 가이드 (KNW-02) | `/v1/guides`로 생성한다 | #88 |
| 브리핑·잔소리 문구 (LIV-02·03·05) | `/v1/briefings`, `/v1/nags`로 생성한다. **예외**: AI 서비스가 실패하면 지금 규칙·템플릿 결과를 쓴다. 정해진 시각의 브리핑과 알림이 AI 장애로 빠지면 안 되기 때문이다. 조용한 시간·하루 한도·스케줄링은 server다 | #89 |
| 가족 지식 (KNW-03, CON-03) | 원본은 server다. 승인·삭제·동의 철회를 AI 색인 API로 보낸다 | #90 |
| 생활 패턴 (LIV-01) | **예외**: server 규칙(완료 간격 평균)을 유지한다. 제공자 호출이 없고, 결과를 설명할 수 있고, 단위 테스트로 고정돼 있다. `/v1/patterns`는 V1에서 쓰지 않는다 | 없음 |
| 장보기 목록 (LIV-06) | **예외**: server 차집합을 유지한다. 같은 결과를 LLM 호출 없이 낸다. `/v1/shopping-lists`는 V1에서 쓰지 않는다 | 없음 |
| 노하우 공유 검토 (KNW-04) | V1은 server 정규식을 유지한다. 검토 보조는 P2다 (ai ADR 0002 §8) | 없음 |
| 공통 생활 지식 (KNW-01) | 원본과 검색 색인은 AI 서비스다(ai ADR 0002 §3). 대화·가이드·추천 근거는 AI 서비스가 찾는다. server `knowledge_document` 표와 앱 조회 API의 처리는 열린 질문 2로 남긴다 | 열린 질문 2 |

### 4. 이슈 범위 나누기

- #80은 모든 기능이 쓰는 공통 부분만 맡는다: 생성 클라이언트, `AI_BASE_URL`·`AI_SERVICE_TOKEN`, 요청 헤더, Problem Details 분기, 통화 티켓 서명.
- 기능별 제공자 호출 제거와 설정·환경 변수 삭제는 #82~#90의 각 이슈가 맡는다.

## Consequences

- 쉬워지는 것:
  - 제공자 키와 과금이 AI 서비스 한 곳에 모인다. server 설정에서 `ANTHROPIC_*`, `OPENAI_*`, `ELEVENLABS_*`가 빠진다.
  - 대화 규칙·금지 표현 가드·평가가 텍스트·음성·통화에서 하나다.
  - 두 레포 ADR이 같은 구조를 말한다.
- 어려워지는 것:
  - 모든 AI 기능이 AI 서비스 가용성에 묶인다. 브리핑·잔소리만 규칙 결과로 대체한다.
  - server가 요청마다 맥락을 조립해 보내야 한다. 가족 지식 색인을 server 원본과 맞춰야 한다.
  - 통화 연결 방식이 바뀌므로 앱 레포 작업이 필요하다 (#85).
  - 음성이 OpenAI 기본 음성에서 ElevenLabs 기본 음성으로 바뀐다. 청취 평가는 ai 레포 ai#51이 맡는다.
- 대체하는 ADR: 0007, 0008, 0009, 0010. ADR 0010의 서버 정책과 ADR 0012는 이 ADR이 이어받는다. ADR 0005는 그대로 유효하다.
- 후속 작업:
  - server: #80, #82, #83, #84, #85, #86, #87, #88, #89, #90
  - ai: [ai#55](https://github.com/CKLOB/mom-is-here-ai/issues/55) 통화 티켓 페르소나, [ai#56](https://github.com/CKLOB/mom-is-here-ai/issues/56) 음색 등록·삭제 API와 클로닝 제공자 ADR (관련 ai#20)

### 열린 질문 (사람이 정한다)

1. `familyId` 기준: server에는 가족 엔티티가 없고 1:1 연결만 있다. 가족 지식을 승인한 부모의 회원 ID로 둘지 정해야 한다. 자녀가 부모 두 명과 연결돼 있으면 AI 서비스는 요청당 `familyId` 하나만 받으므로, 둘 중 하나를 고르거나 ai 레포 계약을 바꿔야 한다 (#90).
2. 공통 지식 조회: server `knowledge_document` 표를 지울지, 앱 조회 API `/v1/knowledge-documents`를 AI `/v1/knowledge/search`로 바꿀지 정해야 한다. ai 검색은 질의어가 필수이고 페이지 넘김이 없어서, 지금 앱 조회(키워드 없는 목록, 페이지)를 그대로 대신하지 못한다.
3. 대화 앱 스트리밍: 앱에 SSE로 중계할지, 지금처럼 완성된 답을 줄지 (#82는 동기 응답으로 시작한다).
4. 브리핑·잔소리 외에 AI 장애 시 규칙 결과로 대체할 기능이 더 필요한지.
5. 생활 패턴·장보기·노하우 검토를 나중에 AI 서비스로 옮길지. 이 ADR은 V1에서 옮기지 않는다.
