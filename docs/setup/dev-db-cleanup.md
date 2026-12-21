# 개발 DB 정리 및 점검 가이드 (#113)

OAuth 전용 로그인 전환(#72, V35)과 Apple refresh token 암호화 전환(#75, V36) 이후, 개발 DB의 기존 이메일 테스트 회원 정리·영향 범위 확인·공통 지식 문서 점검·OAuth 환경 변수 확인 절차를 정리한다.

> **운영 DB에는 실행하지 않는다.** 삭제 여부와 시점은 팀 확인 후 담당자가 직접 결정해 실행한다.

---

## 1. 정리 방식 선택 (일회성 SQL vs 개발 환경 초기화)

| 방식 | 언제 쓰나 | 장단점 |
| --- | --- | --- |
| **일회성 트랜잭션 SQL (권장)** | 이미 가입한 OAuth 테스트 계정과 공통 지식 문서를 유지하고 싶을 때 | 이메일 전용 회원과 연관 데이터만 선택 삭제. 드라이런(`ROLLBACK`)으로 사전 검증 가능 |
| **개발 DB 볼륨 초기화** | 유지할 OAuth 테스트 계정이 전혀 없고 처음부터 깨끗하게 시작하고 싶을 때 | 가장 단순하지만 OAuth 계정·공통 지식(`knowledge_document`, `momishere_ai`)을 모두 다시 적재해야 함 |

아래 절차는 **일회성 트랜잭션 SQL** 기준이다.

---

## 2. 이메일 가입 회원 조회·정리

스크립트 위치: `scripts/dev-db/`

- `01-inspect-email-members.sql`: OAuth 계정(`oauth_account`)이 없는 회원 목록, 테이블별 연관 행 수, OAuth 회원과의 교차 연결(`connection`) 조회 (읽기 전용)
- `02-cleanup-email-members.sql`: 트랜잭션(`BEGIN` ... `ROLLBACK`)으로 감싼 정리 SQL

### FK cascade 주의사항 (V1~V42 기준)

대부분의 회원 연관 테이블은 `ON DELETE CASCADE`로 정리되지만, 아래 두 테이블은 `member` 삭제만으로 지워지지 않으므로 정리 SQL에서 **선행 삭제**한다.

1. `ai_message` (V24): `fk_ai_message_conversation`에 `ON DELETE CASCADE`가 없어 `member`를 바로 지우면 FK 오류가 난다. `ai_conversation`을 통해 대상 회원의 `ai_message`를 먼저 지운다.
2. `family_knowledge_index_task` (V38): `member`/`family_recipe`에 FK를 걸지 않은 동기화 작업 테이블이다. `family_id` 또는 `recipe_id`가 대상 회원에 속한 행을 함께 지운다.
3. `ON DELETE SET NULL`로 남는 참조: 다른 OAuth 회원의 `family_recipe.reviewed_by_member_id`, `ai_message.clone_id`는 자동으로 `NULL`이 된다.
4. `voice_clone`: DB 행은 `CASCADE`로 삭제되지만, 외부 음성(ElevenLabs `provider_voice_id`)이 등록된 테스트 계정이 있다면 조회 결과에서 확인해 별도로 정리한다.

### 실행 순서

```sh
# 1. 삭제 대상 후보와 연관 데이터 조회 (읽기 전용)
docker compose -f docker-compose.prod.yml exec -T db \
  psql -v ON_ERROR_STOP=1 -U "$DB_USERNAME" -d "${DB_NAME:-momishere}" \
  < scripts/dev-db/01-inspect-email-members.sql
```

1. 조회 결과의 **이메일 전용 회원 목록**을 팀에 공유해 유지해야 할 계정이 섞여 있지 않은지 확인한다.
2. 특정 회원을 제외해야 하면 `02-cleanup-email-members.sql`의 `target_email_members` 조건에 `AND m.id NOT IN (...)`을 추가한다.
3. 먼저 **드라이런(기본값 `ROLLBACK;`)**으로 실행해 삭제 건수와 잔여 회원 수를 확인한다.

```sh
# 2. 드라이런 (ROLLBACK 으로 끝나므로 데이터가 바뀌지 않는다)
docker compose -f docker-compose.prod.yml exec -T db \
  psql -v ON_ERROR_STOP=1 -U "$DB_USERNAME" -d "${DB_NAME:-momishere}" \
  < scripts/dev-db/02-cleanup-email-members.sql
```

4. 이상이 없으면 `ROLLBACK;`을 `COMMIT;`으로 바꿔 실제 반영한다.

```sh
# 3. 실제 반영 (드라이런 확인 후에만 실행)
sed 's/^ROLLBACK;$/COMMIT;/' scripts/dev-db/02-cleanup-email-members.sql | \
  docker compose -f docker-compose.prod.yml exec -T db \
  psql -v ON_ERROR_STOP=1 -U "$DB_USERNAME" -d "${DB_NAME:-momishere}"
```

> 삭제한 이메일 회원 중 승인된 `family_recipe`가 AI 색인(`momishere_ai`)에 올라가 있었다면, 필요 시 서버를 `AI_KNOWLEDGE_INDEX_REBUILD=true`로 한 번 띄워 색인을 맞춘 뒤 `false`로 되돌린다 (`.env.example` 참고).

---

## 3. Apple refresh token 영향 범위 확인

`V36__encrypt_apple_refresh_token.sql`(#75)은 평문으로 저장돼 있던 `oauth_account.apple_refresh_token`을 `NULL`로 초기화한다.

```sh
docker compose -f docker-compose.prod.yml exec -T db \
  psql -v ON_ERROR_STOP=1 -U "$DB_USERNAME" -d "${DB_NAME:-momishere}" \
  < scripts/dev-db/03-inspect-apple-refresh-tokens.sql
```

- **영향 범위**: `apple_refresh_token`이 `NULL`인 Apple 회원은 **로그인과 앱 이용은 정상**이며, 회원 탈퇴(`DELETE /v1/members/me`) 시 **Apple 연결 철회(`/auth/revoke`)만 건너뛰어진다.**
- **복구 방법**: 서버에 `APPLE_REFRESH_TOKEN_KEY`(32바이트 base64)가 설정된 상태에서 해당 회원이 Apple로 한 번 다시 로그인하면 `v1:` 접두사가 붙은 암호문으로 자동 재저장된다.

---

## 4. 공통 지식 문서 확인 및 적재 방법

공통 지식 데이터는 현재 **두 곳**에 나뉘어 있다 ([ADR 0015](../adr/0015-server-ai-role-split.md) 참고). 앱 검증 전 둘 다 비어 있지 않은지 확인한다.

### 4-1. AI 서비스 DB (`momishere_ai`) — 맞춤 가이드 생성(`POST /v1/guides`)·대화 근거

`POST /v1/guides`는 AI 서비스의 `/v1/guides`를 호출한다. AI DB에 공통 지식 색인이 비어 있으면 관련 지식을 찾지 못해 **404**가 날 수 있다.

**확인 방법**

```sh
# ai 컨테이너가 healthy 상태인지 확인
docker compose -f docker-compose.prod.yml ps ai

# AI DB(momishere_ai)의 테이블 및 행 수 확인
docker compose -f docker-compose.prod.yml exec -T db \
  psql -U "$DB_USERNAME" -d "${AI_DB_NAME:-momishere_ai}" \
  -c "\dt" \
  -c "SELECT schemaname, relname, n_live_tup FROM pg_stat_user_tables ORDER BY relname;"
```

**적재 방법 (ai 컨테이너 ingest)**

`.env`에 `VOYAGE_API_KEY`, `AI_DB_PASSWORD`가 채워져 있고 `ai` 컨테이너가 떠 있는 상태에서 실행한다. 멱등 스크립트라 다시 돌려도 결과가 같다 (`docs/setup/deploy.md` §3-1).

```sh
docker compose -f docker-compose.prod.yml exec ai python -m scripts.ingest_knowledge
```

### 4-2. 서버 DB (`momishere.knowledge_document`) — 생활 지식 목록(`GET /v1/knowledge-documents`)

앱의 생활 지식 목록 화면은 서버의 `GET /v1/knowledge-documents`(인증 불필요)를 호출하며, 서버 DB의 `knowledge_document` 테이블을 조회한다. `ingest_knowledge`는 AI DB만 채우므로 서버 DB 테이블은 별도로 확인해야 한다.

**확인 방법**

```sh
# 1. DB 직접 조회
docker compose -f docker-compose.prod.yml exec -T db \
  psql -U "$DB_USERNAME" -d "${DB_NAME:-momishere}" \
  -c "SELECT category, COUNT(*) FROM knowledge_document GROUP BY category ORDER BY category;"

# 2. API 응답 확인 (인증 불필요)
curl -s "http://localhost:8080/v1/knowledge-documents?size=5"
```

- `totalElements`가 `0`이면 앱의 생활 지식 목록 화면이 빈 상태로 보인다. (서버 `knowledge_document` 테이블 유지 여부는 [ADR 0015](../adr/0015-server-ai-role-split.md) 열린 질문 2 참고.)

---

## 5. OAuth 환경 변수 누락 시 503 동작과 확인 방법

### 5-1. 누락 시 동작 (`OAuthIdTokenVerifier`, `OAuthProperties`)

| 환경 변수 | 비어 있을 때 동작 |
| --- | --- |
| `GOOGLE_CLIENT_IDS` | Google 로그인(`POST /v1/auth/oauth/login`)이 **HTTP 503** (`"지금은 이 방법으로 로그인할 수 없습니다."`) 반환, 로그에 `OAuth client ids for GOOGLE are not set` 경고 |
| `KAKAO_CLIENT_IDS` | 카카오 로그인이 **HTTP 503** (`"지금은 이 방법으로 로그인할 수 없습니다."`) 반환, 로그에 `OAuth client ids for KAKAO are not set` 경고 |
| `APPLE_CLIENT_IDS` | Apple 로그인이 **HTTP 503** (`"지금은 이 방법으로 로그인할 수 없습니다."`) 반환, 로그에 `OAuth client ids for APPLE are not set` 경고 |
| `KAKAO_ADMIN_KEY` | 로그인은 정상. 회원 탈퇴 시 카카오 연결 끊기만 건너뜀 |
| `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY` | 로그인은 정상. 회원 탈퇴 시 Apple 연결 철회(`/auth/revoke`)만 건너뜀 |
| `APPLE_REFRESH_TOKEN_KEY` | 로그인은 정상. Apple refresh token을 DB에 저장하지 않음 (탈퇴 시 철회 불가). 단, **32바이트 base64가 아닌 잘못된 값**을 넣으면 앱 시작이 실패함 |

> 참고: 공급자 JWKS 공개키 서버(`www.googleapis.com`, `kauth.kakao.com`, `appleid.apple.com`)에 아웃바운드 HTTPS 연결이 실패해도 **HTTP 503** (`"로그인 확인이 잠시 지연되고 있습니다. 잠시 후 다시 시도해 주세요."`)이 반환된다.

### 5-2. 개발 서버 설정 확인 방법

**1) 컨테이너 환경 변수 존재 여부 확인 (비밀 값 출력 없이 확인)**

```sh
docker compose -f docker-compose.prod.yml exec -T app sh -c '
for k in GOOGLE_CLIENT_IDS KAKAO_CLIENT_IDS KAKAO_ADMIN_KEY APPLE_CLIENT_IDS APPLE_TEAM_ID APPLE_KEY_ID APPLE_PRIVATE_KEY APPLE_REFRESH_TOKEN_KEY; do
  eval "v=\${$k:-}"
  if [ -n "$v" ]; then echo "$k=SET"; else echo "$k=EMPTY"; fi
done'
```

**2) 로그인 API 응답 코드로 `*_CLIENT_IDS` 반영 여부 확인**

더미 `idToken`으로 호출했을 때 **401**이 오면 해당 공급자 `*_CLIENT_IDS`가 정상 등록돼 토큰 검증 단계까지 도달한 것이고, **503**이 오면 환경 변수가 비어 있거나 JWKS 통신에 실패한 것이다.

```sh
for p in GOOGLE KAKAO APPLE; do
  printf "%s -> " "$p"
  curl -s -o /dev/null -w "%{http_code}\n" -X POST http://localhost:8080/v1/auth/oauth/login \
    -H "Content-Type: application/json" \
    -d "{\"provider\":\"$p\",\"idToken\":\"dummy\",\"nonce\":\"dummy\"}"
done
# 정상(CLIENT_IDS 설정됨): 401
# 누락(CLIENT_IDS 비어 있음): 503
```

자세한 공급자 콘솔 등록과 키 발급 절차는 [docs/setup/oauth-login.md](oauth-login.md)를 따른다.
