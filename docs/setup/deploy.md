# 서버 배포 준비 계획서 (cklob)

> AI Hub 단계 배포에서는 [ADR 0021](../adr/0021-ai-pgvector-isolation.md)에 따라 AI 전용 `ai-db`와 `ai-db-data`를 사용한다. 아래의 기존 공유 DB 초기화·pgvector 이미지 교체 절차는 적용하지 않는다. 운영 키는 서버 터미널에서만 입력하며 [AI Hub 절차](https://github.com/CKLOB/mom-is-here-ai/blob/develop/docs/setup/ai-hub-gsmsv.md)를 따른다.

코드 밖에서 사람이 해야 하는 일을 정리한다. 결정 배경은 [ADR 0016](../adr/0016-deployment-docker-compose-ghcr.md). 서버 접속 정보는 별도로 공유된 접속 정보 문서를 따른다.

- 서버 PR: `Dockerfile`, `docker-compose.prod.yml`, `.env.example`, `.github/workflows/cd.yml`까지 끝났다. **아래 단계가 끝나야 실제로 자동 배포가 동작한다.**

## 1. 배포 전용 SSH 키 등록

개인 키(`~/.ssh/cklob`)는 CI에 넣지 않는다. 새 키페어를 만들어 공개키만 서버에 등록한다.

- [ ] 로컬에서 새 키페어 생성 (예: `ssh-keygen -t ed25519 -f ~/.ssh/cklob-deploy -C "cklob-cd" -N ""`)
- [ ] 공개키(`~/.ssh/cklob-deploy.pub`)를 서버 `ubuntu` 계정의 `~/.ssh/authorized_keys`에 추가 (기존 줄은 지우지 않고 한 줄 추가)
- [ ] 개인 키(`~/.ssh/cklob-deploy`) 내용을 **화면에 출력하지 않고** GitHub Secret에 등록 (아래 2번)
- [ ] 등록 후 로컬 개인 키 파일을 안전하게 보관하거나 삭제 (GitHub Secret에만 있으면 된다)

> 배포 키는 `authorized_keys`의 `command=`로 묶지 않는다. CD가 같은 키로 `docker-compose.prod.yml`을 scp로 올리기 때문이다. 대신 CD의 외부 Action은 커밋 SHA로 고정해 키가 바뀐 Action 코드로 새지 않게 한다 (`.github/workflows/cd.yml`).

## 2. GitHub 저장소 Secrets 등록

저장소 Settings → Secrets and variables → Actions → New repository secret. 4개 모두 필요하다.

| Secret 이름 | 값 |
|---|---|
| `DEPLOY_SSH_HOST` | `ssh.gsmsv.site` |
| `DEPLOY_SSH_PORT` | `24106` |
| `DEPLOY_SSH_USER` | `ubuntu` |
| `DEPLOY_SSH_KEY` | 1번에서 만든 배포 전용 **개인 키** 전체 내용 |

- [ ] 4개 Secret 등록 완료
- [ ] `gh secret set DEPLOY_SSH_KEY < ~/.ssh/cklob-deploy` 처럼 CLI로 등록하면 터미널에 키 내용이 출력되지 않아 더 안전하다

## 3. 서버에 배포 디렉터리와 `.env` 준비

- [ ] 서버에 `~/mom-is-here-server` 디렉터리 생성
- [ ] `.env.example`을 참고해 같은 위치에 `.env` 작성. 모든 `API_KEY`, `JWT_SECRET`, OAuth 관련 값은 실제 운영 값으로 채운다
- [ ] `.env`는 git에 올리지 않는다 (`.gitignore`에 이미 포함). 서버에서 직접 작성하거나, 안전한 채널로만 전달한다
- [ ] 최초 1회는 `docker-compose.prod.yml`을 서버의 `~/mom-is-here-server`에 수동으로 올려 둔다 (이후로는 CD가 매번 갱신한다)
- [ ] AI 서비스 값도 같은 `.env`에 채운다: `AI_SERVICE_TOKEN`(예: `openssl rand -hex 32`), `CALL_TICKET_SECRET`(32바이트 이상, 서비스 토큰과 다른 값), `AI_ACTION_TOKEN`(앞의 두 값과 다른 값. 비우면 통화 중 말로 시킨 일만 거절한다), `ANTHROPIC_API_KEY`, `VOYAGE_API_KEY`, `ELEVENLABS_API_KEY`, `CALL_MOM_VOICE_ID`·`CALL_DAD_VOICE_ID`(비우면 기본 음성), `CALL_MOM_VOICE_ID_FALLBACK`·`CALL_DAD_VOICE_ID_FALLBACK`(기본 음성이 실패하면 통화 중에도 이걸로 바꿔 이어간다. 비우면 대체 없이 오류로 끝난다). compose가 ai 컨테이너에 그대로 넘긴다
- [ ] `AI_CALL_WS_URL=ws://<외부 주소>:8080/v1/calls`. 외부 포트 8080은 proxy(Caddy)가 받아 `/v1/calls`만 ai로, 나머지는 app으로 보낸다. `/internal`로 시작하는 경로는 404로 막는다
- [ ] `AI_DB_PASSWORD`(ai 전용 DB 계정)를 채운다. URL·SQL 특수문자(`@ : / # '`)는 쓰지 않는다 (예: `openssl rand -hex 24`). ai 컨테이너에는 server 비밀이 넘어가지 않고 compose가 고른 값만 간다
- [ ] FCM 푸시를 쓰려면 `FCM_CREDENTIALS_BASE64`에 운영 Firebase 서비스 계정 키 JSON의 base64 값을 넣는다 (비어 있으면 로그만 남기는 `LoggingPushSender`로 동작한다. 준비 방법은 [docs/setup/fcm-push.md](fcm-push.md))

## 3-1. AI 서비스 이미지 준비 (ai 레포가 private)

- [ ] 서버에서 GHCR 로그인 한 번: `read:packages` 권한만 있는 PAT로 `docker login ghcr.io -u <GitHub 사용자> --password-stdin`
- [ ] ai 레포(CKLOB/mom-is-here-ai)에도 위 2번의 Secrets 4개를 등록한다. ai의 `CD`가 main 머지 때 이미지를 올리고 서버의 ai 컨테이너만 다시 띄운다
- [ ] **ai를 server보다 먼저 main에 머지한다.** `ghcr.io/cklob/mom-is-here-ai` 이미지가 없으면 server CD의 `docker compose pull`이 실패한다
- [ ] 이미 띄운 DB 볼륨이 있으면 ai 계정·DB를 한 번 만든다 (빈 볼륨이면 compose가 자동으로 만든다). `docker-compose.prod.yml`의 `ai-initdb` 내용을 `docker compose -f docker-compose.prod.yml exec -T db psql -U <DB_USERNAME> -d postgres`에 넣어 실행한다
- [ ] 첫 배포 뒤 공통 지식 적재 (다시 돌려도 결과가 같다): `docker compose -f docker-compose.prod.yml exec ai python -m scripts.ingest_knowledge`

## 3-2. AI 임베딩 설정 바꾸기

- 서버의 `.env`에서 `AI_EMBEDDING_*` 6개와 `AI_KNOWLEDGE_MIN_SCORE`, `AI_FAMILY_MIN_SCORE`를 함께 바꾼다. 비우면 compose 기본값을 쓴다. `.ai-hub.env`에 적으면 적용되지 않는다.
- `docker compose -f docker-compose.prod.yml up -d ai`로 적용한다. ai 컨테이너가 다시 만들어져 진행 중인 통화가 끊기므로 통화가 없을 때 한다.
- 전환과 되돌리기의 값과 순서는 ai 레포의 [임베딩 모델 전환 문서](https://github.com/CKLOB/mom-is-here-ai/blob/develop/docs/setup/embedding-migration.md)를 따른다.

## 4. 동작 확인

- [ ] `main` 브랜치에 push (PR 머지) → GitHub Actions `CD` 워크플로의 `build-and-push`, `deploy` 잡이 성공하는지 확인
- [ ] GHCR 패키지(`ghcr.io/cklob/mom-is-here-server`, `ghcr.io/cklob/mom-is-here-ai`)가 생성됐는지 확인. server는 공개, ai는 private이다
- [ ] 서버에서 `docker compose -f docker-compose.prod.yml ps`로 `proxy`, `app`, `ai`, `db`, `redis` 모두 떠 있는지 확인 (app·ai는 `healthy`)
- [ ] 서버에서 `curl -s localhost:8080/actuator/health`로 `{"status":"UP"}` 확인
- [ ] `curl -s localhost:8080/v1/calls`가 ai의 Problem Details(`"code":"NOT_FOUND"`)를 돌려주는지 확인 (proxy가 ai로 보냈다는 뜻)
- [ ] 외부(인터넷)에서 서버 8080 포트로 실제 접근되는지 확인 (학교 네트워크·GSM SV 플랫폼의 포트포워딩 설정은 이 문서 범위 밖이다)

## 5. 배포 중 502 (#232)

`docker compose up -d`는 `app` 컨테이너를 한 번에 하나만 띄운다(옛 컨테이너를 내리고 새 컨테이너를 올린다). 두 `app`이 동시에 뜨지 않으므로
`NaggingScheduler`·안부 전화·색인 작업 같은 `@Scheduled` 작업이 겹쳐 두 번 돌지 않는다.

그 대신 컨테이너가 바뀌는 짧은 동안 `app`이 받을 수 없는 구간이 생긴다. 이를 다음으로 줄인다.

- `app`에 `healthcheck`(`/actuator/health`, `curl`)를 넣어 두 컨테이너의 전환 시점을 Docker가 알 수 있게 한다.
- `application.yml`의 `server.shutdown: graceful`과 `spring.lifecycle.timeout-per-shutdown-phase: 20s`로, 옛 컨테이너가 진행 중인 요청을 끝내고 받기를 멈춘 뒤 종료하게 한다.
- `docker-compose.prod.yml`의 `app` `stop_grace_period: 30s`로, graceful shutdown이 끝낼 시간(20s)보다 Docker의 SIGKILL 유예가 더 길게 한다.
- Caddy(`proxy`)의 `app:8080` 쪽 `reverse_proxy`에 `lb_try_duration 50s`를 둬서, 옛 컨테이너가 받기를 멈춘 뒤 새 컨테이너가 뜰 때까지 Caddy가 요청을 최대 50초 붙들고 재시도하게 한다. 50초는 종료 유예 30초와 부팅 약 19초를 더한 값이다. 이 구간은 앱에서 지연으로 보일 뿐 502로 보이지 않는다.
- Caddy는 app에 연결하지 못한 요청만 다시 보낸다. app이 이미 받은 POST는 두 번 처리될 수 있어 다시 보내지 않는다. 그래서 app이 내려가는 순간에 걸린 POST는 드물게 502가 난다.
- `/v1/calls*` (AI 통화 WebSocket) 쪽은 그대로다. 이 구간에서 끊길 수 있다.

### Caddy 설정을 바꿀 때

`docker-compose.prod.yml`의 `configs.caddyfile`만 고치고 배포하면 된다. 서버에서 손으로 `--force-recreate` 하지 않는다.

- `docker compose up -d`는 `configs` 내용이 바뀌어도 떠 있는 `proxy`를 다시 만들지 않는다. 그래서 같은 내용을 `proxy`의 라벨에도 넣는다(YAML 앵커라 한 곳만 고친다). 내용이 바뀌면 라벨이 바뀌어 `proxy`를 다시 만들고, 그대로면 건드리지 않는다.
- CD는 먼저 `caddy validate`로 새 설정을 검사한다. 잘못됐으면 배포가 실패하고 떠 있는 `proxy`와 `app`은 그대로 남는다. 서버의 `docker-compose.prod.yml`은 이미 잘못된 파일로 바뀌어 있으니, 고쳐서 다시 배포하기 전에는 서버에서 `up -d`를 손으로 실행하지 않는다.
- CD는 `proxy`를 `app`보다 먼저 바꾼다. `proxy`가 바뀌는 1초 미만 동안은 새 연결이 거부될 수 있다. `caddy:2` 이미지가 새로 나온 배포에서도 `proxy`가 바뀐다.
