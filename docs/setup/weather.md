# 날씨 API 설정 (기상청 단기예보)

`GET /v1/calendar/today`의 날씨 정보와 브리핑 날씨 항목을 활성화하려면 공공데이터포털에서 기상청 단기예보 API 키를 발급받아 `.env`에 넣어야 한다 (ADR 0020).

키를 넣지 않아도 서버는 정상 기동하며, 날씨 필드만 `null`로 응답한다.

## 1. API 키 발급

1. [공공데이터포털](https://www.data.go.kr)에 로그인한다.
2. **기상청_단기예보 ((구)_동네예보) 조회서비스**를 검색해 활용신청한다 (자동 승인).
3. 마이페이지 → 활용신청 현황 → 상세보기에서 **일반 인증키 (Decoding)** 값을 복사한다.
   - 주의: Encoding 키가 아니라 **Decoding 키**를 사용한다. 서버가 요청 시 URL 인코딩을 처리한다.

## 2. 환경 변수 설정

운영 서버 `.env`에 아래 값을 추가하고 서버를 재시작한다.

```dotenv
WEATHER_KMA_SERVICE_KEY=<복사한 Decoding 인증키>
```

선택 설정(기본값으로 충분하며 필요할 때만 바꾼다):

| 변수 | 기본값 | 설명 |
|---|---|---|
| `WEATHER_KMA_BASE_URL` | `https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0` | 기상청 단기예보 API 기본 URL |
| `WEATHER_KMA_CONNECT_TIMEOUT` | `2s` | 연결 타임아웃 |
| `WEATHER_KMA_READ_TIMEOUT` | `5s` | 응답 타임아웃 |
| `WEATHER_CACHE_TTL` | `1h` | 지역·시간 단위 Redis 캐시 TTL |

## 3. 호출량 참고

- 개발계정 무료 한도: 일 10,000건 (운영계정 신청 시 트래픽 증량 가능)
- 서버는 17개 광역 시·도 × 1시간 단위로 Redis에 캐시하므로 최대 408건/일 이내로 동작한다.
