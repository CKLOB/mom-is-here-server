# 0021. AI 지식 DB 분리

- 상태: 제안
- 날짜: 2026-12-18

## Context

GSMSV에서 Spring Boot가 `postgres:17`과 기존 `mom-is-here-server_db-data` 볼륨을 사용한다. 이 DB에는 pgvector가 없다. AI 지식 검색을 위해 pgvector가 필요하지만 기존 DB 이미지를 교체하면 현재 앱에 불필요한 중단과 롤백 위험이 생긴다.

## Decision

AI 전용 `ai-db` 서비스를 `pgvector/pgvector:pg17`로 실행하고 전용 `ai-db-data` 볼륨을 사용한다. FastAPI만 해당 DB에 접속한다. Spring Boot는 기존 `db` 서비스와 볼륨을 유지한다. 앱과 AI 간 호출은 기존 `AI_BASE_URL=http://ai:8000`과 서비스 토큰을 쓴다.

## Consequences

DB 컨테이너가 하나 늘어난다. AI DB 백업과 자원 모니터링이 별도로 필요하다. 기존 Spring Boot DB는 AI 배포를 위해 이미지나 데이터 볼륨을 변경할 필요가 없다. AI DB 복원은 AI 지식 재색인과 가족 지식 동기화 상태를 함께 확인해야 한다.
