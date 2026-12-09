# 0002. 인증 방식

- 상태: Superseded by [0012](0012-oauth-only-login.md)
- 날짜: 2026-12-08

## Context

모든 기능이 사용자 식별을 전제로 하지만 인증이 아직 없다 (#6). 기획서(`07-flow-mvp.md` 공통 온보딩)는 "가입 → 설정 → 기본 AI"만 명시하고 소셜 로그인 여부는 정하지 않았다. V1은 하드웨어 없는 모바일 앱이고 외부 IdP 연동은 범위 밖 결정(`03-feature-list.md` 02 범위 축소)과 맞물려 있어, 가장 단순하게 시작할 수 있는 방식을 고른다.

## Decision

- 이메일 + 비밀번호 자체 인증만 지원한다. 소셜 로그인은 이번 ADR 범위 밖이며 필요해지면 별도 ADR로 추가한다.
- 비밀번호는 BCrypt로 해시해 저장한다 (`spring-boot-starter-security`의 `BCryptPasswordEncoder`).
- 토큰은 JWT access token(단명, 30분)과 서버 보관 refresh token(14일)을 함께 쓴다.
  - access token은 상태 없이 검증한다 (`io.jsonwebtoken:jjwt`).
  - refresh token은 해시로 DB에 저장해 로그아웃·탈퇴 시 즉시 무효화할 수 있게 한다. 재발급마다 회전(rotate)한다.
- 대안으로 검토한 세션 쿠키 방식은 모바일 앱 클라이언트에 적합하지 않아 버렸다.

## Consequences

- 보호된 API는 `Authorization: Bearer <access token>` 헤더가 필요하다.
- 회원 탈퇴 시 `member` 행을 지우면 연결된 `refresh_token` 행도 함께 지워진다 (FK cascade).
- 소셜 로그인을 추가하려면 `member`에 가입 방식 구분 컬럼과 별도 ADR이 필요하다.
