# Redis 준비 계획서 (refresh token 저장소)

코드 밖에서 사람이 해야 하는 일을 정리한다. 결정 배경은 [ADR 0014](../adr/0014-refresh-token-store-redis.md), 서버 작업은 #74.

서버는 refresh token을 Redis에만 저장한다. **Redis가 없으면 로그인·재발급·로그아웃·탈퇴가 실패한다.**

## 1. 로컬 개발

- [ ] `docker compose up -d`로 PostgreSQL과 Redis(`redis:8`)를 함께 띄운다.
- [ ] 6379 포트가 이미 쓰이면 `REDIS_PORT`를 바꾼다. docker compose와 앱이 같은 변수를 읽는다.

## 2. 운영·스테이징 Redis 준비

- [ ] Redis **6.2 이상**을 준비한다 (`GETDEL` 명령을 쓴다). 호환 서비스(Valkey 등)도 `GETDEL`을 지원하면 된다.
- [ ] 단일 노드 또는 primary-replica 구성으로 둔다. 서버 설정은 Redis Cluster·Sentinel 접속을 다루지 않는다.
- [ ] 영속화(AOF 또는 RDB 스냅샷)를 켠다. 데이터를 잃으면 모든 사용자가 다시 로그인해야 한다.
- [ ] `maxmemory-policy`는 `noeviction`으로 둔다. 다른 정책이면 메모리가 찼을 때 refresh token이 지워져 사용자가 로그아웃된다.
- [ ] 비밀번호(`requirepass` 또는 관리형 서비스의 인증 토큰)를 켜고, 서버에서만 접근하도록 네트워크를 막는다. 인터넷에 열지 않는다.
- [ ] 관리형 서비스가 전송 구간 암호화(TLS)를 쓰면 `REDIS_SSL_ENABLED=true`로 둔다.
- [ ] 용량: 로그인 세션 하나가 키 하나(약 200바이트)와 회원 목록 항목 하나를 쓴다. 가장 작은 인스턴스로 시작한다.

## 3. 서버 환경 변수

| 변수                | 값                          | 기본값      | 비밀 여부 |
| ------------------- | --------------------------- | ----------- | --------- |
| `REDIS_HOST`        | Redis 호스트                | `localhost` |           |
| `REDIS_PORT`        | Redis 포트                  | `6379`      |           |
| `REDIS_PASSWORD`    | Redis 비밀번호              | 없음        | **비밀**  |
| `REDIS_SSL_ENABLED` | TLS로 접속하면 `true`       | `false`     |           |

refresh token TTL은 기존 `JWT_REFRESH_EXPIRATION_DAYS`(기본 14)를 그대로 쓴다.

## 4. 배포

- [ ] Redis를 먼저 준비하고 환경 변수를 넣은 뒤 서버를 배포한다.
- [ ] DB 마이그레이션 `V37__drop_refresh_token.sql`이 적용된다. `refresh_token` 테이블이 지워지고, **기존 refresh token은 모두 무효가 된다.** 사용자는 다시 로그인한다. 앱은 재발급 401을 받으면 로그인 화면으로 보낸다 (기존 동작).
- [ ] 배포 후 `/actuator/health`가 `UP`인지 확인한다. Redis에 접속하지 못하면 `DOWN`이다.
- [ ] 로그인 → 재발급 → 같은 refreshToken으로 다시 재발급(401) → 로그아웃 → 재발급(401) 순서로 확인한다.
- [ ] 다른 열린 PR과 마이그레이션(V37)·ADR(0014) 번호가 겹치지 않는지 머지 순서에 맞춰 확인한다.

## 5. 운영 중 확인

- 키 구조: `auth:refresh-token:{해시}`(회원 ID, TTL 있음), `auth:member-refresh-tokens:{회원 ID}`(SET, TTL 있음).
- 특정 회원을 강제로 로그아웃시키려면 그 회원의 목록에 있는 해시의 토큰 키와 목록 키를 지운다. accessToken은 만료(30분)까지 남는다.
- Redis 장애 중에는 로그인·재발급이 500으로 실패한다. 이미 받은 accessToken으로 부르는 다른 API는 만료 전까지 동작한다.
