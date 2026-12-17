# 장보기 재료 보유 확인 후보 명세

서버와 앱이 맞춰야 하는 "집에 있는지 알려줘" 후보 생성 규칙과 API 계약이다 (이슈 #119).

## 1. 후보 생성 규칙

사용자의 장보기 목록(`shopping_item`)과 보유 물품(`owned_item`)을 기준으로 보유 여부를 물어볼 재료 후보를 최대 **10개**까지 내려준다.

### 우선순위

1. **레시피에서 담은 미구매 항목** (`source = RECIPE`, `checked = false`)
   - 최근에 담은 순(`createdAt DESC`)으로 정렬한다.
   - 이유 문구: `sourceName`이 있으면 `"{sourceName}에 필요해요"` (예: `"김치찌개에 필요해요"`), 비어 있으면 `"레시피에 필요해요"`.
2. **과거 구매 완료 항목 중 재확인 시점이 지난 항목** (`checked = true`)
   - 같은 재료가 여러 번 구매 체크되어 있으면 가장 최근 구매 시각(`createdAt`) 하나만 기준으로 삼는다.
   - 가장 최근 구매로부터 **14일 이상** 지난 항목만 후보에 올린다.
   - 최근 구매 순(`createdAt DESC`)으로 정렬한다.
   - 이유 문구:
     - 14~29일 경과: `"{주}주 전 구매 · 남았을까요?"` (예: `"2주 전 구매 · 남았을까요?"`)
     - 30~59일 경과: `"지난달 구매 · 남았을까요?"`
     - 60일 이상 경과: `"{개월}달 전 구매 · 남았을까요?"` (예: `"2달 전 구매 · 남았을까요?"`)

### 제외 및 중복 제거 규칙

- **이미 보유 확인된 재료 제외**: `owned_item`에 등록된 재료는 모두 후보에서 뺀다.
  - 현재 보유 물품(`owned_item`)에는 자동 만료 기간이 없으며, 사용자가 직접 삭제(`DELETE /v1/shopping/owned-items/{ownedItemId}`)할 때까지 유효하다.
- **이미 미구매 장보기 목록에 담긴 항목**: `checked = false`인 수동(`MANUAL`) 항목은 이미 구매할 예정이므로 2순위(과거 구매 재확인) 후보에서 뺀다.
- **이름 정규화**: 앞뒤 공백 제거 및 소문자화(`trim().lowercase()`) 기준으로 중복을 제거한다. 같은 재료가 1순위와 2순위에 모두 있으면 1순위만 남긴다.

### 현재 데이터 범위

- 냉장고 요리 추천(`POST /v1/fridge/recommendations`)은 추천 결과를 DB에 저장하지 않으므로, 사용자가 레시피에서 장보기에 담은 항목(`POST /v1/shopping/items/from-recipe`)을 기준으로 한다.
- `shopping_item`은 레시피 이름(`source_name`)만 저장하고 레시피 ID를 저장하지 않으므로, `relatedRecipeId`는 현재 `null`을 반환한다.

## 2. API

인증(`Authorization: Bearer <accessToken>`)이 필요하며, 로그인한 회원 본인의 데이터만 대상으로 한다.

### 재료 보유 확인 후보 조회

`GET /v1/shopping/pantry-suggestions`

응답 `200 OK`

```json
[
  {
    "name": "김치",
    "reason": "김치찌개에 필요해요",
    "relatedRecipeId": null
  },
  {
    "name": "참기름",
    "reason": "지난달 구매 · 남았을까요?",
    "relatedRecipeId": null
  }
]
```

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| `name` | `string` | 보유 여부를 물어볼 재료 이름 |
| `reason` | `string` | 사용자에게 표시할 추천 이유 |
| `relatedRecipeId` | `number \| null` | 연관된 레시피 ID (없으면 `null`) |

- 후보가 없으면 빈 배열 `[]`을 반환한다.
