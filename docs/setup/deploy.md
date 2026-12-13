# 운영 배포 (인스턴스 한 대, 컨테이너 분리)

server · PostgreSQL · Redis를 `docker-compose.prod.yml`로 띄운다. AI 서비스 컨테이너는 server 연동(#79, #80) 뒤에 붙인다 (CKLOB/mom-is-here-ai#54).

## 준비

- Docker Engine과 Compose 플러그인이 있는 Linux 인스턴스. 메모리 2GB 이상 권장 (이미지 빌드에 Gradle이 돈다)
- 보안 그룹·방화벽: `HOST_PORT`(기본 8080)만 연다. DB·Redis는 호스트 포트를 열지 않는다
- 외부 서비스 키: [oauth-login.md](oauth-login.md), Anthropic·OpenAI·ElevenLabs API 키

## 첫 배포

```bash
git clone https://github.com/CKLOB/mom-is-here-server.git && cd mom-is-here-server
git switch main
cp .env.prod.example .env   # 값 채우기
docker compose -f docker-compose.prod.yml up -d --build
curl localhost:8080/actuator/health   # {"status":"UP"}
```

DB 스키마는 server가 뜰 때 Flyway가 만든다.

## 갱신

```bash
git pull
docker compose -f docker-compose.prod.yml up -d --build server
```

## 확인·문제 해결

```bash
docker compose -f docker-compose.prod.yml ps
docker compose -f docker-compose.prod.yml logs -f server
```

## 아직 없는 것

- HTTPS: 도메인이 정해지면 리버스 프록시(Caddy 등)를 compose에 추가한다. 그 전까지 iOS 앱은 ATS 때문에 HTTP로 붙지 못한다
- DB 백업: 볼륨 `db-data`를 주기적으로 `pg_dump`한다. 자동화는 별도 이슈로 다룬다
