# 0020. 날씨 제공자 선택: 기상청 단기예보 공공 API

- 상태: 제안
- 날짜: 2026-12-18

## Context

`CalendarService`는 `WeatherProvider` 인터페이스를 통해 `GET /v1/calendar/today` 응답의 `weather`와 브리핑 날씨 항목을 만든다 (`docs/plan/05-life-care.md` LIV-05, #108).

ADR 0004는 초기 설계 단계에서 OpenWeatherMap을 제안하고 실제 구현 대신 항상 `null`을 돌려주는 `UnavailableWeatherProvider`만 두었다. 실제 구현을 넣을 시점에 한국 대상 서비스("엄빠")에 맞는 제공자, 무료 호출 한도, 지역 코드 매핑, 캐시 전략을 확정해야 한다.

## Decision

- 날씨 제공자로 **기상청 단기예보 조회서비스 공공 API(`VilageFcstInfoService_2.0/getVilageFcst`)**를 사용한다.
  - 한국 독립생활 청년 대상 국내 서비스이므로 기상청 공식 예보 데이터가 국내 지역 정확도 면에서 가장 적합하다.
  - 공공데이터포털 개발계정은 신용카드 등록 없이 일 10,000건 무료이며, 운영계정 신청 시 트래픽 증량이 가능하다.
  - `getVilageFcst` 한 번의 호출로 기온(`TMP`), 하늘상태(`SKY`: 맑음·구름 많음·흐림), 강수형태(`PTY`: 비·비/눈·눈·소나기)를 함께 받아 `WeatherForecast(regionCode, summary, temperatureCelsius)`와 `BriefingSupport.toAiWeather()`의 한국어 요약 키워드에 바로 맞출 수 있다.
- 검토한 대안
  - **OpenWeatherMap (Current Weather 2.5 / One Call 3.0)**: REST 인터페이스가 단순하고 전 세계 좌표를 지원하지만, 국내 국지 강수·하늘상태 정확도가 기상청보다 떨어지는 경우가 있고 한국어 설명(`lang=kr`)이 어색해 별도 코드 매핑이 필요하다. 또한 One Call 3.0은 무료 구간(일 1,000건) 이용에도 결제 수단 등록이 필요하다.
- 지역 코드(`regionCode`) 매핑
  - 한국 17개 광역 시·도 행정표준코드 2자리(`11` 서울 ~ `50` 제주, 강원 `42`/`51` 및 전북 `45`/`52` 신·구 코드 모두 지원)와 5~10자리 법정동코드 접두사, 영문 코드(`SEOUL`, `KR-11` 등), 한글 시도명을 각 시·도 대표 기상청 격자 좌표(`nx`, `ny`)로 매핑한다.
  - 매핑되지 않는 `regionCode`는 예외를 던지지 않고 `null`을 반환한다.
- 지역·시간 단위 Redis 캐시
  - 이미 운영 중인 Redis(`StringRedisTemplate`, ADR 0014)에 `weather:kma:forecast:{정규화 시도코드}:{yyyyMMddHH(KST)}` 키로 예보를 캐시한다 (기본 TTL 1시간).
  - 17개 시·도 × 24시간 기준 최대 **408건/일**만 외부 호출하므로 일 10,000건 무료 한도의 약 4% 수준으로 충분하며, DAU가 늘어도 호출량은 지역 수에만 비례한다.
  - Redis 장애 시에는 경고 로그만 남기고 캐시를 건너뛰어 기상청 API를 직접 조회한다(fail-open).
- 자격 증명 미설정 및 장애 대체
  - `WEATHER_KMA_SERVICE_KEY`(공공데이터포털 일반 인증키 Decoding)가 비어 있으면 외부 호출과 캐시 조회 없이 `null`을 반환한다. 키가 없어도 서버는 정상 기동한다.
  - 기상청 API 오류·타임아웃·비정상 응답(`resultCode != "00"`) 시에도 예외를 전파하지 않고 `null`을 반환해 `GET /v1/calendar/today`와 브리핑 생성이 깨지지 않게 한다.
- `WeatherForecast` 응답 필드(`regionCode`, `summary`, `temperatureCelsius`)와 `GET /v1/calendar/today` 계약은 그대로 유지한다.
- 이 ADR은 ADR 0004의 날씨 제공자 선택 부분을 대체한다. (ADR 0004의 캘린더 연동 결정은 그대로 유지한다.)

## Consequences

- `WEATHER_KMA_SERVICE_KEY`를 운영 `.env`에 넣으면 앱의 오늘 날씨 카드와 브리핑 `WEATHER` 항목·AI 브리핑 날씨 조건이 즉시 동작한다. 키 발급 절차는 `docs/setup/weather.md`에 정리한다.
- 시·도 대표 격자 기준이라 같은 광역 시·도 내 세부 시·군·구 간 기온 차이는 반영하지 않는다. 추후 시·군·구 단위 정확도가 필요하면 `KmaRegionGrid` 매핑 테이블만 확장하면 된다.
- 공공데이터포털 서비스 키는 쿼리 파라미터로 전달되므로 로그에 요청 URL 전체가 남지 않도록 주의해야 한다.
