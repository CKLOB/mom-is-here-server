# 0002. LLM 공급자: Anthropic Claude API

- 상태: 제안
- 날짜: 2026-12-08

## Context

기본 엄빠 AI(AI-01)는 부모 등록 없이 생활 질문에 답하고, 공통 생활 지식을 근거로 출처를 함께 보여 줘야 한다 ([04-ai-eomppa.md](../plan/04-ai-eomppa.md) AI-01, 02 AI 답변 원칙). 답변에서 제안한 집안일은 작업 생성(#14)으로 이어지므로 답변을 구조화된 형태로 받아야 한다. 서버가 호출할 LLM 공급자와 호출 방식을 정해야 한다.

## Decision

- 공급자는 Anthropic Claude API, 기본 모델은 `claude-sonnet-5-5`로 한다. 모델 ID는 `ANTHROPIC_MODEL` 환경 변수(`ai.anthropic.model`)로 바꾼다.
- 공식 Java SDK 대신 Spring `RestClient`로 `POST /v1/messages`를 직접 호출한다. 엔드포인트 하나만 쓰므로 새 의존성을 들이지 않는다.
- API 키는 `ANTHROPIC_API_KEY` 환경 변수로만 받고 저장소에 커밋하지 않는다. 키가 없으면 앱은 뜨고 AI API만 503으로 응답한다.
- 응답은 스트리밍하지 않는다. 생활 질문 답변은 짧고, 앱에서 한 번에 보여 줘도 된다. 스트리밍은 체감 지연이 문제가 될 때 별도로 정한다.
- 답변 형식은 구조화 출력(`output_config.format`, JSON Schema)으로 `answer`, `usedSourceIds`, `suggestedTasks`를 받는다. 자유 텍스트를 파싱하지 않는다.
- 안전 분류기 거절에 대비해 서버 측 대체 모델(`fallbacks: "default"`, `anthropic-beta: server-side-fallback-2026-07-01`)을 켠다.
- 검토한 대안
  - OpenAI API 등 다른 공급자: 이 기능에 필요한 구조화 출력과 한국어 답변은 비슷하게 제공한다. 오너가 정한 기본값인 Anthropic으로 시작하고, 품질이나 비용 비교 결과로 바꿀 때는 새 ADR을 쓴다.
  - 공식 SDK: 타입과 재시도를 제공하지만 지금은 호출이 하나뿐이다. 도구 호출이나 스트리밍이 필요해지면 다시 검토한다.
  - Spring AI: 공급자 추상화가 장점이지만 공급자 하나만 쓰는 지금은 과하다.

## Consequences

- 공급자 응답 형식에 직접 의존한다. 요청 조립과 응답 파싱은 `domain/ai/chat/ChatPrompt.kt`에 모아 두고 단위 테스트로 고정한다.
- 공급자 오류는 내부 내용을 숨기고 `ExpectedException`으로 바꾼다. 429, 503, 529와 연결 실패는 503, 그 밖의 오류는 502, 답변 거절은 422로 응답한다.
- 재시도는 하지 않는다. 요청 한도 초과가 잦으면 `retry-after`를 따르는 재시도를 붙인다.
- `fallbacks`를 지원하지 않는 모델로 바꾸면 요청 본문의 `fallbacks`와 `anthropic-beta` 헤더를 함께 빼야 한다.
- 질문 원문과 근거 문서가 외부 API로 나간다. 개인정보 처리 방침에 반영해야 한다.
