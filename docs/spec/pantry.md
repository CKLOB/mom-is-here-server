# 집에 있는 재료와 냉장고 추천 명세

집에 있는 재료 목록, 장보기 구매 기록, 냉장고 사진 인식, 요리 추천의 계약이다 (이슈 #228). 보유 확인 후보는 [pantry-suggestions.md](pantry-suggestions.md), 유통기한 알림은 [daily-care.md](daily-care.md)에 있다.

새 요청 필드는 모두 선택값이다. 보내지 않는 앱은 전과 같이 동작한다.

## 1. 분류

장보기 항목과 보유 물품의 응답에는 `category`가 항상 있다.

| 값 | 뜻 |
| --- | --- |
| `FOOD` | 식재료. 요리 추천에 쓴다 |
| `HOUSEHOLD` | 휴지·세제 같은 생활용품. 요리 추천에 쓰지 않는다 |

- 추가·수정 요청에 `category`를 넣으면 그 값을 쓴다.
- 넣지 않으면 레시피에서 담은 항목은 `FOOD`, 나머지는 서버가 이름으로 짐작한다. 자주 사는 생활용품 이름(한·영·일)이 들어 있으면 `HOUSEHOLD`, 아니면 `FOOD`다.

## 2. 집에 있는 재료 (`owned_item`)

- `GET /v1/shopping/owned-items` → `[{ id, name, confirmedAt, expiresOn, quantity, category }]`. 추천 화면은 `FOOD`만 채운다.
- `POST /v1/shopping/owned-items` `{ name, expiresOn?, quantity?, category? }`. 같은 이름(앞뒤 공백·대소문자 무시)이 있으면 새로 만들지 않고 보낸 값만 바꾼 뒤 그 물품을 돌려준다.
- `DELETE /v1/shopping/owned-items/{id}`: 다 썼을 때 지운다.

## 3. 샀다고 표시하기

`PATCH /v1/shopping/items/{id}/check`

- `checked: true`: 구매를 기록한다. `FOOD`면 분량과 함께 보유 물품으로 옮긴다. 같은 이름이 이미 있으면 확인 시각만 새로 고치고 적어 둔 분량과 유통기한은 그대로 둔다. `HOUSEHOLD`는 구매만 기록한다.
- `checked: false`
  - 산 지 **하루 안**이면 잘못 누른 것으로 본다. 구매 기록과 그때 새로 생긴 보유 물품을 지운다. 그 뒤에 유통기한을 적었거나 다시 확인한 물품은 남긴다.
  - 하루가 지났으면 다시 사려는 것으로 본다. 구매 기록과 보유 물품을 모두 남긴다.
- 이미 같은 값이면 아무것도 바꾸지 않는다.
- 이 기능 전에 체크한 항목은 산 시각을 몰라 기록하거나 옮기지 않는다.

구매 기록(`purchase`)에는 이름, 분량, 분류, 산 시각과 다시 살 때 제안에 답한 날만 담는다. 장보기 항목이나 보유 물품을 지워도 남고 탈퇴하면 지운다. 조회 API는 없고 [생활 패턴 분석](life-pattern.md)의 다시 살 때 제안에 쓴다.

## 4. 냉장고 사진 인식

`POST /v1/fridge/scans`, `GET /v1/fridge/scans/{id}`, `PUT /v1/fridge/scans/{id}/ingredients`의 응답

```json
{
  "id": 5,
  "ingredients": ["두부", "대파"],
  "createdAt": "2026-12-23T09:00:00Z",
  "candidates": [
    { "name": "두부", "quantity": 0.5, "unit": "모", "uncertain": true },
    { "name": "대파", "quantity": null, "unit": null, "uncertain": false }
  ],
  "recognitionFailed": false
}
```

- `candidates`는 `ingredients`와 같은 재료를 같은 순서로 담는다. 분량은 AI가 사진으로 짐작한 값이다.
- `recognitionFailed: true`는 AI 서비스를 쓰지 못했거나 사진을 처리하지 못한 것이다. `false`인데 재료가 비어 있으면 보이는 재료가 없는 것이다. 이 기능 전에 만든 스캔은 모두 `false`다.
- 재료를 확인·수정하면 이름이 같은 재료의 분량은 남고 `uncertain`은 `false`가 된다.
- 찾은 재료를 자동으로 보유 물품에 넣지 않는다. 사용자가 확인한 것만 `POST /v1/shopping/owned-items`로 넣는다.

## 5. 요리 추천

`POST /v1/fridge/recommendations` `{ ingredients, excludeTitles? }`

- `ingredients`는 1~100개, 이름은 100자까지다.
- `excludeTitles`(50개까지)에 최근 추천한 요리 이름을 넣으면 결과에서 뺀다. 띄어쓰기와 대소문자는 무시한다. 서버는 추천 이력을 저장하지 않는다.
- 가족 레시피는 AI에 보내기 전에 빼고, 일반 요리는 AI 응답에서 뺀다. 그래서 뺀 만큼 결과가 줄고 모두 빠지면 빈 배열이다.
- "10분 안에" 같은 조리 시간 조건은 없다. AI 계약(`/v1/recipes`)에 시간 조건과 요리별 조리 시간이 없어 지킬 수 없다.
