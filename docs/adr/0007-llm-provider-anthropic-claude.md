# 0007. LLM 공급자: Anthropic Claude API

- 상태: Superseded by [0015](0015-server-ai-role-split.md)
- 날짜: 2026-12-08

## Context

기본 엄빠 AI(AI-01)는 부모 등록 없이 생활 질문에 답하고, 공통 생활 지식을 근거로 출처를 함께 보여 줘야 한다 ([04-ai-eomppa.md](../plan/04-ai-eomppa.md) AI-01, 02 AI 답변 원칙). 답변에서 제안한 집안일은 작업 생성(#14)으로 이어지므로 답변을 구조화된 형태로 받아야 한다. 서버가 호출할 LLM 공급자와 호출 방식을 정해야 한다.

## Decision

- 공급자는 Anthropic Claude API, 기본 모델은 `claude-opus-5-5`로 한다. 모델 ID는 `ANTHROPIC_MODEL` 환경 변수(`ai.anthropic.model`)로 바꾼다.
- 공식 Java SDK `com.anthropic:anthropic-java`로 메시지 API를 호출한다. Kotlin은 Java SDK를 쓴다. SDK가 `anthropic-version` 헤더, 타입별 예외, 일시 오류 재시도(기본 2번)를 맡는다. `fallbacks`가 베타라서 베타 메시지 엔드포인트 `client.beta().messages()`를 쓴다.
- API 키는 `ANTHROPIC_API_KEY` 환경 변수로만 받고 저장소에 커밋하지 않는다. 키가 없으면 앱은 뜨고 AI API만 503으로 응답한다.
- 응답은 스트리밍하지 않는다. 생활 질문 답변은 짧고, 앱에서 한 번에 보여 줘도 된다. 스트리밍은 체감 지연이 문제가 될 때 별도로 정한다.
- 답변 형식은 구조화 출력(`output_config.format`, JSON Schema)으로 `answer`, `usedSourceIds`, `suggestedTasks`를 받는다. 자유 텍스트를 파싱하지 않는다.
- 안전 분류기 거절에 대비해 서버 측 대체 모델(`fallbacksDefault()`, 베타 `server-side-fallback-2026-07-01`)을 켠다.
- effort는 `low`로 둔다. 생활 질문은 짧은 대화라 응답 시간을 줄인다.
- 검토한 대안
  - OpenAI API 등 다른 공급자: 이 기능에 필요한 구조화 출력과 한국어 답변은 비슷하게 제공한다. 오너가 정한 기본값인 Anthropic으로 시작하고, 품질이나 비용 비교 결과로 바꿀 때는 새 ADR을 쓴다.
  - `RestClient`로 HTTP 직접 호출: 의존성은 없지만 요청과 응답 타입, 재시도, 오류 분류를 직접 관리해야 한다. 공급자 API가 바뀔 때 따라가기 어렵다.
  - Spring AI: 공급자 추상화가 장점이지만 공급자 하나만 쓰는 지금은 과하다.

## Consequences

- SDK 타입에 의존한다. 요청 조립과 응답 파싱은 `domain/ai/chat/ChatPrompt.kt`와 `ClaudeClient.kt`의 순수 함수로 두고, 실제 API 없이 단위 테스트로 고정한다.
- 새 의존성 `anthropic-java`와 OkHttp가 들어온다.
- 공급자 오류는 내부 내용을 숨기고 `ExpectedException`으로 바꾼다. SDK 재시도 뒤에도 남은 429, 503, 504, 529와 연결 실패는 503, 그 밖의 오류는 502, 답변 거절은 422로 응답한다.
- `fallbacks`를 지원하지 않는 모델로 바꾸면 `fallbacksDefault()`와 베타 플래그를 함께 빼야 한다.
- 질문 원문과 근거 문서가 외부 API로 나간다. 개인정보 처리 방침에 반영해야 한다.
