# 0016. 배포: Docker Compose + GHCR + GitHub Actions CD

- 상태: 제안
- 날짜: 2026-12-14

## Context

엄빠 서버를 학교 교내 VM(`cklob`, ssh.gsmsv.site:24106, Ubuntu 22.04, 2 vCPU, 메모리 실측 3.9GiB)에 올려야 한다. 서버에는 Docker만 설치되어 있고 Java, nginx는 없다. 레포에는 아직 Dockerfile도 배포 파이프라인도 없다 (CI는 빌드·테스트까지만, [0001](0001-server-tech-stack.md) 범위 밖).

서버 리소스가 작아 서버 안에서 직접 `./gradlew bootJar`를 돌리면 CPU·메모리 부담이 크고, 빌드 중 다른 요청을 받기도 어렵다.

## Decision

- **빌드는 GitHub Actions 러너에서, 서버는 이미지를 pull만 한다.** CI 러너에서 Docker 이미지를 빌드해 GHCR(`ghcr.io/cklob/mom-is-here-server`)에 올린다. 레포와 패키지가 공개라 서버에 레지스트리 로그인(PAT)이 필요 없다.
- **오케스트레이션은 Docker Compose.** 단일 VM에 `app`(Spring Boot) + `db`(PostgreSQL 17) + `redis`(refresh token 저장소, [0014](0014-refresh-token-store-redis.md)) 세 컨테이너만 있고 트래픽도 작아, k8s 같은 별도 오케스트레이터는 과하다고 보고 제외했다. 운영용 정의는 `docker-compose.prod.yml`로 분리하고, 기존 `docker-compose.yml`(로컬 DB 전용)은 그대로 둔다.
- **CD는 GitHub Actions, `main` push 트리거.** `.github/workflows/cd.yml`이 이미지를 빌드·push한 뒤 SSH로 서버에 접속해 `docker compose pull && up -d`를 실행한다. 블루/그린 같은 무중단 전환은 지금 규모에서 필요하지 않다고 보고 제외했다 — 재기동 중 짧은 다운타임은 감수한다.
- **시크릿은 서버의 `.env` 파일로.** `ANTHROPIC_API_KEY`, `JWT_SECRET` 등은 GitHub Actions가 다루지 않고, 서버에만 있는 `.env`를 컨테이너가 `env_file`로 읽는다. 키 목록은 `.env.example`로 레포에 남긴다.
- **배포 전용 SSH 키.** CI가 서버에 접속하는 키는 사용자 개인 키(`~/.ssh/cklob`)와 분리된 별도 키페어를 쓴다. 유출 시 영향 범위를 좁히기 위해서다.
- **HTTPS는 범위 밖.** 지금은 8080 포트를 평문 HTTP로 직접 연다. TLS·리버스 프록시·도메인 연결은 필요해지면 별도 ADR로 결정한다.

## Consequences

- 서버는 Gradle·JDK를 설치할 필요가 없다. 빌드 부하도 없다.
- `main`에 머지되면 자동으로 운영 서버에 반영된다. 되돌리려면 이전 `sha-<커밋>` 태그로 수동 pull하거나 revert 커밋을 push한다.
- 서버 쪽 최초 설정(배포 키 등록, `.env` 작성, GitHub Secrets 등록)은 사람이 한 번 해야 한다 (`docs/setup/deploy.md`).
- HTTPS가 없어 자격 증명이 평문으로 오간다. 앱이 실사용자 데이터를 다루기 시작하면 이 ADR을 넘어서는 후속 결정이 필요하다.
- DB가 단일 컨테이너라 백업·복구 전략이 없다. 데이터가 중요해지면 별도로 다뤄야 한다.
