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

`POST /v1/fridge/recommendations` `{ ingredients, excludeTitles?, maxCookMinutes? }` → `[{ source, familyRecipeId, title, ingredients, missingIngredients, steps, cookMinutes, usedIngredients, unusedIngredients }]`

- `ingredients`는 1~100개, 이름은 100자까지다.
- `excludeTitles`(50개까지, 각 200자까지)에 최근 추천한 요리 이름을 넣으면 결과에서 뺀다. 띄어쓰기와 대소문자는 무시한다. 서버는 추천 이력을 저장하지 않는다.
- `maxCookMinutes`(5~1440)는 손질부터 완성까지 걸리는 최대 시간(분)이다. 범위를 벗어나면 AI를 부르지 않고 400이다. 이 시간을 넘거나 시간을 모르는 요리는 뺀다. 가족 레시피도 같다.
- `cookMinutes`는 대략의 조리 시간(분)이다. 가족 레시피에 가족이 적은 `cookMinutes`가 있으면 그 값이고, 없으면 AI가 어림한 값이다. 모르면 `null`이다. `maxCookMinutes`도 이 값으로 거른다. 앱은 "약 N분"으로 보여 준다.
- 조건에 맞는 요리가 모자라도 채우지 않는다. 하나도 없으면 빈 배열이다.

두 조건은 AI(`/v1/recipes`)에도 넘기고, 서버가 응답을 받은 뒤 한 번 더 거른다. 조건을 보내지 않으면 AI 요청에도 넣지 않는다.

AI가 이 조건을 모르는 옛 버전이면 새 필드를 무시하고 `cookMinutes`를 주지 않는다. 그때는 다음과 같다.

- `maxCookMinutes`를 보내면 모든 요리의 시간을 모르므로 항상 빈 배열이다. 그래서 AI, 서버, 앱 순서로 배포한다.
- `excludeTitles`만 보내면 서버가 받은 뒤에 뺀다.

AI가 시간 조건은 알지만 가족이 적은 조리 시간을 모르는 버전이면, 가족 레시피도 AI가 어림한 값으로 거르고 내려준다.

### 쓴 재료와 안 쓴 재료

요리마다 요청의 `ingredients`를 둘로 나눠 준다 (이슈 #269).

```json
{
  "title": "계란말이",
  "usedIngredients": ["계란"],
  "unusedIngredients": [
    { "name": "두부", "reason": "NOT_USED" },
    { "name": "똥", "reason": "NOT_FOOD" }
  ]
}
```

| `reason` | 뜻 |
| --- | --- |
| `NOT_USED` | 음식이지만 이 요리에 쓰지 않는다 |
| `NOT_FOOD` | 음식 재료가 아니다. 세제나 약처럼 먹으면 위험한 것도 여기에 든다. 어떤 요리에도 쓰지 않는다 |

- 이름은 사용자가 적은 그대로다. 적은 재료는 모두 둘 중 한쪽에 한 번만 나온다. 같은 이름을 두 번 적어도 한 번만 나온다.
- 요리에 "달걀"로 적혀도 사용자가 "계란"을 적었으면 `usedIngredients`에는 "계란"이 들어간다. 같은 재료인지는 AI가 판단한다.
- 음식인지 헷갈리는 것은 `NOT_FOOD`로 하지 않는다.
- 쓴 재료를 모르면 두 필드가 함께 `null`이다. AI가 옛 버전이거나 모델이 답하지 않은 때다. 앱은 `null`이면 이 정보를 보여 주지 않는다. 빈 배열은 "없음"이다.
- 적은 것이 모두 음식이 아니면 `422`다. `message`는 회원 언어(한·영·일)로 쓴 안내여서 앱이 그대로 보여 준다. 빈 배열로 답하면 앱이 조건에 맞는 요리가 없을 때와 구분하지 못한다. 이 `message`를 읽지 않는 앱은 일반 오류 문구를 보여 준다.
- 서버는 추천에 보낸 재료와 이 판정을 저장하지 않는다.
