# mom-is-here-server

엄빠 앱의 백엔드 서버 레포 (Kotlin/Spring).

## Docs

- `docs/plan/` — 제품 기획서. 기능·범위를 판단하기 전에 `docs/plan/README.md` 목차를 보고 필요한 파일만 읽는다 (기능 목록·V1 범위는 `03`, 화면 구성은 `08`). 기준 문서는 docx이고 md는 변환본이다. 에이전트는 기획서를 수정하지 않는다.
- `docs/adr/` — Architecture Decision Record. 되돌리기 어려운 기술 결정(스택, 아키텍처, 외부 서비스, 데이터 모델, 레포 간 API 계약)을 내릴 때 `0000-template.md`를 복사해 다음 번호로 `NNNN-kebab-title.md`를 만든다. 승인된 ADR은 고치지 않는다. 결정이 바뀌면 새 ADR을 만들고 이전 ADR 상태를 `Superseded by`로 바꾼다.
- `docs/spec/` — 기능 명세. 서버·앱이 맞춰야 하는 동작, API 요청·응답, 오류 코드, 규칙.
- `docs/setup/` — 외부 서비스 콘솔 등록, 키 발급, 환경 변수처럼 코드 밖에서 사람이 해야 하는 준비 작업 계획서.
- 운영 배포: `docs/setup/deploy.md` (`docker-compose.prod.yml`). 로컬 개발용 `docker-compose.yml`과 헷갈리지 않는다.
- 다른 종류의 문서가 필요하면 `docs/<kind>/`를 만들고 이 목록에 한 줄 추가한다.
