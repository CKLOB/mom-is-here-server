# 0001. 서버 기술 스택

- 상태: 제안
- 날짜: 2026-12-08

## Context

서버 레포에 애플리케이션 코드가 없어 기능 개발을 시작할 골격이 필요하다. 엄빠 V1은 모바일 앱의 API 서버로, 일정·생활 이력·레시피·가족 연결 같은 관계형 데이터를 다룬다 ([01-overview.md](../plan/01-overview.md)). 레포 이름과 하네스 규칙(`.agents/skills/kotlin-spring-arch`)은 Kotlin/Spring을 전제로 한다.

## Decision

| 영역 | 선택 | 버전 |
|---|---|---|
| 언어 | Kotlin | 2.2.21 |
| 런타임 | JDK | 21 (LTS) |
| 프레임워크 | Spring Boot (Web, Validation, Actuator) | 3.5.16 |
| 빌드 | Gradle Kotlin DSL + Wrapper | 8.14.3 |
| DB | PostgreSQL | 17 (로컬 `docker-compose.yml`) |
| ORM | Spring Data JPA (Hibernate) | Boot 관리 |
| 마이그레이션 | Flyway | Boot 관리 |
| API 문서 | springdoc-openapi | 2.8.9 |
| 린트 | ktlint (`org.jlleitschuh.gradle.ktlint`) | 14.2.0 |

- 오류 응답은 `ExpectedException(message, status)` 하나로 던지고 `GlobalExceptionHandler`가 `{status, message}`로 바꾼다. 성공 응답은 감싸지 않고 DTO를 그대로 반환한다 (`api-design` 스킬).
- Spring Boot 4.x 대신 3.5.x: 4.x는 Jackson 3·Spring Framework 7 전환으로 springdoc 등 생태계 호환이 아직 따라오는 중이다. 3.5는 3.x의 마지막 라인으로 안정적이다. 4.x 이전은 별도 ADR로 결정한다.
- MySQL 대신 PostgreSQL: JSON(B)·배열 타입이 생활 이력·AI 응답 메타데이터 저장에 유리하고, 이후 pgvector로 벡터 검색을 붙일 수 있다.
- `ddl-auto` 대신 Flyway: 스키마 변경을 리뷰 가능한 SQL로 남긴다 (`.claude/rules/database.md`). Hibernate는 `validate`만 한다.
- Liquibase는 XML/YAML 추상화가 이 규모에 과하다고 보고 제외했다.

## Consequences

- `./gradlew build` 하나로 컴파일·ktlintCheck·단위 테스트가 돈다.
- 로컬 실행에 Docker가 필요하다. 5432 포트가 이미 쓰이면 `DB_PORT`와 `DB_URL`을 함께 바꾼다.
- 첫 엔티티를 추가할 때 `src/main/resources/db/migration/V1__*.sql`을 함께 만든다. 그 전까지 Flyway는 "No migrations found" 경고를 남긴다.
- CI(#5), 인증(#6)은 이 ADR 범위 밖이다.
