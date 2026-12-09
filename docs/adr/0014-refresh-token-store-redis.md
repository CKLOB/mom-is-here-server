# 0014. refresh token 저장소를 Redis로 옮기기

- 상태: 제안
- 날짜: 2026-12-10

## Context

ADR 0002는 refresh token을 해시로 PostgreSQL `refresh_token` 테이블에 저장하기로 했다. ADR 0013도 이 토큰 정책(access 30분, refresh 14일 회전, 해시 저장)을 그대로 따른다 (#74).

- 만료된 행은 따로 지우지 않으면 테이블에 남는다. 정리 배치를 새로 만들어야 한다.
- 재발급은 "조회 → 삭제 → 발급"이다. 같은 refresh token으로 동시에 두 번 요청하면 둘 다 조회에 성공할 수 있다.
- 재발급은 앱이 30분마다 부르는 요청이다. 그때마다 DB 트랜잭션과 커넥션을 쓴다.

## Decision

- refresh token은 Redis에만 저장한다. `refresh_token` 테이블, 엔티티, 리포지토리는 없앤다 (`V36__drop_refresh_token.sql`).
- 의존성은 `org.springframework.boot:spring-boot-starter-data-redis` 하나를 추가한다 (버전은 Spring Boot가 관리, 클라이언트는 기본값 Lettuce). `StringRedisTemplate`만 쓰고 Redis 리포지토리는 끈다.
- 키 구조
  - `auth:refresh-token:{토큰 SHA-256 해시}` = 회원 ID. TTL은 refresh token 만료 기간(`JWT_REFRESH_EXPIRATION_DAYS`, 기본 14일). 만료된 토큰은 Redis가 지운다.
  - `auth:member-refresh-tokens:{회원 ID}` = 그 회원의 토큰 해시 집합(SET). 토큰을 발급할 때마다 TTL을 만료 기간으로 다시 맞춘다. 로그아웃·탈퇴 때 이 목록의 토큰 키와 목록을 지운다.
  - 원문은 저장하지 않는다. 해시만 저장하는 것은 ADR 0002와 같다.
- 재발급은 `GETDEL`로 토큰을 꺼낸다. 명령 하나가 원자적이라 같은 토큰으로 동시에 요청해도 한 요청만 회원 ID를 받고, 나머지는 401이다. `GETDEL` 때문에 Redis 6.2 이상이 필요하다.
  - Lua 스크립트로 발급·삭제까지 묶는 방식은 버렸다. 토큰 키와 회원 목록 키는 슬롯이 달라 Redis Cluster에서 쓸 수 없고, 한 번만 쓰이게 하는 데는 `GETDEL`로 충분하다.
- 서비스 코드는 `RefreshTokenStore` 인터페이스(저장, 꺼내기, 회원 토큰 모두 삭제)만 안다. Redis 구현은 `RedisRefreshTokenStore`다. 단위 테스트는 Redis 없이 돈다.
- 탈퇴는 DB 트랜잭션 안에서 Redis 토큰을 지운다. Redis가 실패하면 탈퇴가 롤백되고 사용자가 다시 요청한다.
- 재발급·로그아웃 API의 요청·응답은 바꾸지 않는다.
- 검토한 대안
  - PostgreSQL에 두고 만료 행을 배치로 지우고 `DELETE ... RETURNING`으로 원자성을 얻기: 새 인프라가 필요 없다. 하지만 정리 배치를 직접 만들어야 하고, TTL이 필요한 다른 데이터(일회용 nonce, 횟수 제한 등)가 생길 때마다 같은 일을 반복한다.
  - 인메모리(서버 프로세스) 저장: 서버를 재시작하거나 여러 대로 늘리면 토큰을 잃는다.

## Consequences

- 서버가 뜨려면 PostgreSQL에 더해 Redis가 필요하다. 로컬은 `docker compose up`으로 함께 뜬다. 운영 준비는 `docs/setup/redis.md`.
- Redis가 죽으면 로그인, 재발급, 로그아웃, 탈퇴가 실패한다. 이미 받은 accessToken은 만료(30분)까지 쓸 수 있다. `/actuator/health`에 Redis 상태가 함께 나온다.
- Redis 데이터를 잃으면 모든 사용자가 다시 로그인해야 한다. 운영 Redis는 영속화(AOF 또는 RDB)를 켠다.
- 배포 직후 기존 DB의 refresh token은 무효가 된다. 사용자는 다시 로그인한다.
- 회원을 지워도 DB FK cascade로 토큰이 지워지지 않는다. 회원을 지우는 코드는 `RefreshTokenStore.deleteAllByMemberId`를 불러야 한다.
- 쓰이지 않고 만료된 토큰의 해시는 회원 목록(SET)에 남는다. 목록은 마지막 발급 후 만료 기간이 지나거나 로그아웃하면 지워진다. 회원당 목록이 커지면 만료 시각을 점수로 둔 sorted set으로 바꾼다.
- 로그아웃이 목록을 읽은 직후 같은 회원에게 발급된 토큰은 남을 수 있다. DB 때도 같은 틈이 있었다.
- ADR 0002는 이미 0013으로 대체된 상태라 고치지 않는다. refresh token 저장 위치에 관해서는 이 ADR이 0002와 0013의 해당 부분을 대체한다.
