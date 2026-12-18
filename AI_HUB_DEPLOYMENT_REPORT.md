# GSM SV AI Hub 배포·통합 최종 보고

- 기준일: 2026-12-18 (Asia/Seoul)
- 운영 호스트: `cklob` (`gsmsv`)
- 상태: **GSMSV의 기존 Spring Boot → FastAPI → AI Hub 실제 경로 동작 확인**
- 배포 방식: 기존 `docker-compose.smoke.yml` + `docker-compose.ai-stage.yml` 오버레이. GHCR·Caddy 기반 운영 Compose 전환은 아직 수행하지 않음.

## 변경 및 PR

| 저장소 | 브랜치 | 커밋 | PR |
|---|---|---|---|
| `mom-is-here-ai` | `feat/ai-hub-integration` | `51bcf86` | [#63](https://github.com/CKLOB/mom-is-here-ai/pull/63) |
| `mom-is-here-server` | `feat/ai-hub-gsmsv-deployment` | `6b4887a`, `93028de`, `0875233`, `0eed783`, `169d7b3` | [#128](https://github.com/CKLOB/mom-is-here-server/pull/128) |

두 PR은 `develop` 대상이며 열려 있다. **병합하지 않았다.** AI 저장소의 기존 `.idea/` 미추적 항목은 건드리지 않았다.

AI 변경 파일: `.env.example`, `app/ai_hub.py`, `app/config.py`, `app/knowledge/embedding.py`, `app/llm.py`, `app/main.py`, `scripts/ingest_knowledge.py`, `scripts/knowledge_search.py`, `tests/test_ai_hub.py`, `docs/adr/0006-ai-hub-provider.md`, `docs/setup/ai-hub-gsmsv.md`.

서버 변경 파일: `.env.example`, `.gitignore`, `docker-compose.ai-stage.yml`, `docker-compose.prod.yml`, `docs/adr/0021-ai-pgvector-isolation.md`, `docs/setup/deploy.md`, `src/test/kotlin/com/cklob/momishere/global/ai/CallTicketIssuerTest.kt`.

## 배포 구성과 이미지

| 서비스 | 현재 이미지·상태 |
|---|---|
| Spring Boot | 기존 `mom-is-here-server:develop-smoke`, `sha256:40596a307faf84db96a52dfa4998cec2929056cfca2279166b67614dff04576f`; health HTTP 200 |
| FastAPI | 커밋 태그 `mom-is-here-ai:sha-51bcf86`, `sha256:099e5866b63cd229a236345f24e06cefcd2ef187e58645a94ab00658150e0db6`; healthy |
| Spring Boot DB | 기존 `postgres:17`, 기존 `mom-is-here-server_db-data` 볼륨 유지 |
| AI DB | 별도 `pgvector/pgvector:pg17`, `mom-is-here-server_ai-db-data` 볼륨; `vector` 확장 설치 |
| Redis | 기존 컨테이너·볼륨 유지 |

Spring Boot의 `AI_BASE_URL`은 내부 `http://ai:8000`이다. AI 서비스만 외부 `https://jeb.https.gsmsv.site/v1`에 접속한다. LLM은 `flash-next`, 임베딩은 `embeddinggemma-2` 768차원이다. 기존 Anthropic·Voyage 구현은 설정 기반 롤백용으로 남겼다. AI·AI DB에는 호스트 공개 포트가 없다. 기존 8080 포트는 Spring Boot가 계속 사용한다.

운영자가 입력한 키는 GSMSV의 권한 600인 `.ai-hub.env`로 이동했다. 기존 `.env`에서는 제거했으며 환경 변수 **이름 확인 결과** FastAPI 컨테이너에만 존재하고 Spring Boot 컨테이너에는 없다. 키 값은 보고서·Git·PR·검증 출력에 기록하지 않았다.

## 실제 검증 결과

| 범위 | 결과 |
|---|---|
| Python | `ruff check .`, `mypy app scripts` 통과; 전체 테스트 **532 passed, 14 skipped**. 로컬 pgvector 등 외부 환경 테스트는 건너뜀 |
| Kotlin | JDK 21에서 Gradle `build` 통과(전체 서버 테스트 포함). 서버 PR [CI](https://github.com/CKLOB/mom-is-here-server/actions/runs/50236298399)도 빌드·ktlint·테스트 통과. 전역 JDK 25 설정은 Kotlin 컴파일러와 호환되지 않아 별도 Gradle 홈 사용 |
| Docker·Compose | AI 이미지 빌드, 단계·운영 Compose 구성 검증, 컨테이너 health 통과 |
| FastAPI 인증 | 무인증 401, 유효 서비스 토큰과 잘못된 본문 422 |
| 실제 `flash-next` | 한국어 텍스트 생성, 구조화 JSON, 동기·비동기 스트리밍 확인 |
| 실제 비전 | 합성 빨간 PNG의 색상 `red` 확인. 합성 과일 그림의 냉장고 API HTTP 200; 토마토 후보로 반환되어 사용자 확인 필요 |
| 실제 `embeddinggemma-2` | 768차원 벡터 확인. 공통 지식 25개 청크 색인, FastAPI 검색 HTTP 200, 쌀 보관 출처 검색 확인 |
| RAG 대화 | FastAPI `/v1/chat` SSE에서 `done` 1개, `error` 0개, 출처 포함 확인 |
| 실제 종단 간 | 합성 회원 JWT로 기존 Spring Boot `/v1/ai-conversations` 호출 HTTP 200, AI 답변 수신. FastAPI 접근 로그의 원본 IP가 Spring Boot 컨테이너 IP와 일치 |
| 재시작 복구 | FastAPI·Spring Boot 재시작 후 health 회복 및 같은 종단 간 합성 대화 HTTP 200 재확인 |
| 데이터 정리 | 합성 회원·대화·메시지 삭제 후 합성 회원 0건 확인. AI 지식 25건 유지 |

제공자 로그에는 모델, 상태, 지연, 임베딩 개수, Spring Boot가 전달한 `X-Request-Id`만 기록한다. 프롬프트·이미지·키는 기록하지 않는다. 일시적 429는 비스트리밍 호출에서 최대 1회 재시도하고, 일일 할당량 초과는 재시도하지 않는다. 동기·비동기 LLM 호출은 단일 FastAPI 프로세스에서 공유 슬롯으로 직렬화한다.

## 백업과 롤백

- 기존 Spring Boot DB: `~/mom-is-here-server/backups/momishere-before-ai-hub.dump` (`pg_dump -Fc`, 130,242바이트).
- AI DB: `~/mom-is-here-server/backups/momishere-ai-after-ingestion.dump` (`pg_dump -Fc`, 112,710바이트).
- 두 파일 모두 `pg_restore -l`로 형식을 확인했다. 별도 복원 시험은 수행하지 않았다.
- 문제가 나면 단계 오버레이 없이 기존 smoke Compose의 `app`을 재생성하여 `AI_BASE_URL` 연결을 해제한다. 기존 Spring Boot 이미지·DB·Redis 볼륨은 유지한다. AI 컨테이너는 이전 이미지 태그 또는 Anthropic/Voyage 설정으로 되돌릴 수 있다. DB 백업 복원은 무결성 문제가 확인된 경우에만 수행한다.

## 미검증·운영 위험

- **GHCR 게시 미완료:** 기존 CD는 `main` 병합 시에만 이미지를 게시한다. 이 PR은 병합하지 않았다. 커밋 태그의 로컬 이미지는 GSMSV에 남아 있고 Compose 재기동이 가능하다. GHCR 수동 게시 시도는 자동 승인 검토에서 `blocked by policy`로 거절되어 실행되지 않았다.
- **운영 Compose·Caddy 전환 미실행:** 기존 8080 바인딩 및 데이터 보존을 위해 검증된 smoke+AI 오버레이를 실제 운영 상태로 유지한다. `docker-compose.prod.yml`은 구성 검증만 했다.
- 서버 PR의 최신 통화 티켓 `history` 직렬화 보강은 로컬 빌드와 CI에서 검증했다. 실행 중인 Spring Boot는 기존 `develop-smoke` 이미지이므로 이 커밋 자체는 운영 이미지에 반영되지 않았다. 검증한 텍스트 대화 경로는 그 기존 이미지에서 실제 동작했다.
- ElevenLabs STT·TTS·음성 클로닝 및 실시간 통화 전체 파이프라인은 실제 자격 증명·동의 조건을 확인하지 않아 검증하지 않았다. Supertonic은 STT·클로닝 대체 능력을 확인하지 못해 채택하지 않았다.
- 실제 할당량 소진·키 만료는 유발하지 않았다. 오류 분기는 모의 응답 테스트로 확인했다. 계정 기준 LLM 일일 10,000 크레딧·동시 요청 1개, 임베딩 일일 1,000회, 키 기본 30일 유효기간을 운영에서 감시해야 한다.
- 동시성 슬롯은 단일 FastAPI 프로세스 안에서만 공유된다. 같은 AI Hub 계정을 다른 프로세스가 사용하면 계정 전체 조율이 필요하다.
- 개인정보 및 AI Hub 데이터 처리 정책 검토 전까지 합성 데이터만 외부 AI Hub에 보냈다. 가족 지식 레코드는 현재 없으며 실제 가족 지식의 모델 변경 재색인은 미검증이다.
