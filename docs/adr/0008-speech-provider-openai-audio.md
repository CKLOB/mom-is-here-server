# 0008. 음성 STT·TTS 공급자로 OpenAI 오디오 API 사용

- 상태: Superseded by [0015](0015-server-ai-role-split.md)
- 날짜: 2026-12-08

## Context

AI-04 음성 대화는 사용자의 음성 질문을 텍스트로 바꾸고(STT), AI 답변을 기본 합성 음성으로 읽어 준다(TTS)
([04-ai-eomppa.md](../plan/04-ai-eomppa.md) AI-04). 다음 작업인 AI-06 AI 엄빠 통화(#20)는 실시간 양방향 음성
대화라서 스트리밍 STT·TTS가 필요하다.

LLM 공급자는 Anthropic Claude다. 근거는 ADR 0007 (LLM 공급자)이다. Anthropic API에는 STT·TTS가 없어서 음성 공급자를 따로 정해야 한다.

제약:

- 한국어 인식률과 한국어 합성 음성이 자연스러워야 한다.
- #20에서 실시간 스트리밍을 쓸 수 있어야 한다.
- 새 Gradle 의존성 없이 Spring `RestClient`로 HTTP 호출을 할 수 있으면 좋다.
- 통화 녹음·보관은 기본 비활성화다([08-screens.md](../plan/08-screens.md) 04). 공급자 쪽 보관도 짧아야 한다.

## Decision

OpenAI 오디오 API를 음성 공급자로 쓴다.

- STT: `POST /v1/audio/transcriptions`, 기본 모델 `gpt-4o-mini-transcribe`, `language=ko`.
- TTS: `POST /v1/audio/speech`, 기본 모델 `gpt-4o-mini-tts`, 기본 음성 `coral`, mp3 출력.
- 모델과 음성은 환경 변수(`OPENAI_STT_MODEL`, `OPENAI_TTS_MODEL`, `OPENAI_TTS_VOICE`)로 바꾼다. 키는 `OPENAI_API_KEY`로만 넣는다. 키가 없으면 음성 API가 503으로 응답한다.
- 공식 Java SDK 대신 Spring `RestClient`로 HTTP API를 부른다. 새 의존성이 없다.
- #20의 실시간 통화 설계는 아직 정하지 않았다(Consequences의 미결 질문 참고).

### 검토한 공급자

아래 가격은 2026-12-08에 공식 가격 페이지 검색 결과로 확인한 값이다. 확인하지 못한 값은 "확인 필요"로 적는다.
도입 전 공식 페이지에서 다시 확인한다.

| 항목 | OpenAI 오디오 API | Google Cloud Speech-to-Text·Text-to-Speech | NAVER CLOVA Speech·CLOVA Voice |
|---|---|---|---|
| 한국어 STT | `gpt-4o-transcribe`, `gpt-4o-mini-transcribe`, `whisper-1`이 한국어를 지원한다. 한국어 인식률 비교 자료는 확인 필요 | Chirp 모델이 한국어를 지원한다. 한국어 인식률 비교 자료는 확인 필요 | 공식 소개에 "국내 가장 높은 수준의 한국어 인식률"이라고 적혀 있다(자사 주장). 독립 비교는 확인 필요 |
| 한국어 TTS | 다국어 음성(예: `coral`)으로 한국어를 읽는다. 한국어 억양의 자연스러움은 확인 필요 | 한국어 전용 음성(Standard, WaveNet, Neural2, Chirp 3: HD)이 있다. 음성별 한국어 지원 목록은 확인 필요 | 한국어 전용 음성이 많다. 상세 목록은 확인 필요 |
| 스트리밍(#20) | Realtime API(WebSocket·WebRTC)로 음성 입력·출력을 실시간으로 주고받는다. 한국어 품질은 확인 필요 | STT는 gRPC 스트리밍 인식, TTS는 스트리밍 합성을 제공한다. 세부 조건은 확인 필요 | CLOVA Speech는 gRPC 실시간 스트리밍 인식을 제공한다. CLOVA Voice 스트리밍 여부는 확인 필요 |
| 연동 | API 키 하나, Bearer 헤더, REST(multipart·JSON) | 서비스 계정 OAuth 토큰 또는 API 키. 공식 Java SDK는 gRPC 의존성을 추가한다 | NCP 콘솔 키, REST·gRPC. Java SDK는 확인 필요 |
| STT 가격 | `gpt-4o-mini-transcribe` 분당 $0.003 | Standard(Chirp 포함) 분당 $0.016(월 50만 분까지), 사용량이 많으면 더 낮다 | 사용 시간 과금. 장문 인식 예시는 10초 5원, 32초 15원이다. 실시간 스트리밍 단가는 확인 필요 |
| TTS 가격 | `gpt-4o-mini-tts`는 토큰 과금(텍스트 입력 100만 토큰당 $0.6, 오디오 출력 100만 토큰당 $12). 분당 환산 값은 확인 필요 | 100만 자당 Standard·WaveNet $4, Neural2 $16, Chirp 3: HD $30(페이지별로 값이 달라 확인 필요) | 확인 필요 |
| 데이터 보관 | API 데이터는 기본으로 학습에 쓰지 않는다. 남용 감시 로그는 최대 30일 보관한다. `/v1/audio/transcriptions`는 남용 감시 보관 없음으로 표시되고 ZDR 대상이다(표 확인 필요). `/v1/audio/speech`, Realtime API 보관 조건은 확인 필요. ZDR은 OpenAI 사전 승인이 필요하다 | 확인 필요 | 확인 필요 |

고른 이유:

- 키 하나와 REST 호출로 STT·TTS를 모두 쓴다. 연동 비용이 가장 작다.
- 확인한 STT 단가가 세 후보 중 가장 낮다.
- 전사 엔드포인트의 공급자 쪽 보관이 짧다(표 확인 필요).

버린 대안:

- Google Cloud: 한국어 전용 TTS 음성이 많고 스트리밍도 된다. 하지만 서비스 계정 인증과 gRPC SDK 의존성이 필요하고 STT 단가가 더 높다. OpenAI의 한국어 TTS가 부족하면 TTS만 Google로 바꾸는 안을 다시 본다.
- NAVER CLOVA: 한국어 특화가 강점이다. 하지만 가격과 TTS 스트리밍 조건을 확인하지 못했고, STT·TTS·실시간을 한 API로 묶기 어렵다.

## Consequences

- 쉬워지는 것: 음성 공급자가 LLM과 따로라서 Claude 답변 흐름은 바뀌지 않는다.
- 어려워지는 것: LLM(Anthropic)과 음성(OpenAI) 두 공급자의 키, 요금, 장애를 따로 관리한다.
- 확인 필요: 한국어 TTS 억양 품질을 실제 음성으로 듣고 판단한다. 부족하면 TTS 공급자를 바꾸는 새 ADR을 쓴다.
- 확인 필요: 제3자 요약에 따르면 `gpt-4o-mini-tts`와 `gpt-4o-mini-transcribe`의 지원 종료 일정이 잡혀 있다. OpenAI 공식 페이지에서 확인하지 못했다. 종료되면 환경 변수로 모델을 바꾼다.
- 서버는 음성 파일과 전사 결과를 저장하지 않는다. 녹음·보관 기본 비활성화([08-screens.md](../plan/08-screens.md) 04)를 따른다. 사용자가 보낸 질문 텍스트는 AI 대화(#8)가 저장하므로 전사 결과를 따로 저장하면 같은 데이터가 두 곳에 생긴다. 공급자 쪽 보관은 위 표의 데이터 보관 행을 따른다.
- 미결 질문(#20): OpenAI Realtime API를 쓰면 대화를 ADR 0007 (LLM 공급자)이 정한 Claude가 아니라 OpenAI 모델이 맡는다. #20은 Realtime API와 스트리밍 STT → Claude → TTS 파이프라인 중 하나를 골라야 한다. 이 ADR은 둘 중 무엇도 정하지 않는다.
