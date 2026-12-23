# 회원 프로필 · 표시 이름 · 언어 명세

연결된 가족에게 표시되는 이름(`displayName`)과 회원 언어(`language`)의 조회·수정과 노출 범위 계약이다.

## 1. 기본값과 수정 규칙

- 가입 시 소셜 계정 이름(요청 `nickname` → 공급자 토큰 이름 → `회원`)을 `member.nickname`에 저장하고, 이를 표시 이름(`displayName`)의 기본값으로 쓴다.
- 가입 시 `member.language`의 기본값은 `KO`이며, `KO`, `EN`, `JA` 중 하나를 저장한다.
- 사용자는 언제든 `PATCH /v1/members/me`로 표시 이름 또는 언어를 바꿀 수 있다. 생략한 필드는 기존 값을 유지한다.
- 표시 이름은 앞뒤 공백을 지우고 저장하며, 비어 있거나 50자를 넘으면 `400`이다.
- 저장된 `language`는 AI 서비스 요청(`language: "ko" | "en" | "ja"`), 통화 티켓 클레임, 스케줄러 푸시 제목·문구, 안부 전화 발신자 이름, 브리핑·날씨 요약, 초대 링크 페이지 `<html lang>`에 사용한다.

## 2. 내 프로필 API

### 2-1. 내 프로필 조회

`GET /v1/members/me` (인증 필요)

응답 `200`

```json
{
  "id": 7,
  "email": "mom@example.com",
  "nickname": "김영희",
  "displayName": "김영희",
  "language": "KO",
  "createdAt": "2026-01-01T00:00:00Z",
  "onboardingCompletedAt": "2026-01-01T00:05:00Z"
}
```

| 필드                    | 설명                                                             |
| ----------------------- | ---------------------------------------------------------------- |
| `id`                    | 회원 ID                                                          |
| `email`                 | 공급자가 알려 준 이메일. 없을 수 있다 (`null`)                   |
| `nickname`              | 표시 이름(닉네임). `displayName`과 같은 값                       |
| `displayName`           | 연결된 가족에게 보이는 표시 이름                                 |
| `language`              | 회원 언어 (`KO` \| `EN` \| `JA`, 기본값 `KO`)                    |
| `createdAt`             | 가입 시각                                                        |
| `onboardingCompletedAt` | 온보딩 완료 시각(ISO-8601). `null`이면 온보딩 미완료 상태        |

### 2-2. 내 프로필 수정

`PATCH /v1/members/me` (인증 필요)

요청

```json
{
  "displayName": "민지 엄마",
  "language": "EN"
}
```

| 필드          | 필수 | 설명                                                |
| ------------- | ---- | --------------------------------------------------- |
| `displayName` | X    | 앞뒤 공백을 제외한 1~50자 표시 이름. 생략 시 유지   |
| `language`    | X    | 회원 언어 (`KO` \| `EN` \| `JA`). 생략 시 유지      |

응답 `200` — `GET /v1/members/me`와 같은 형식.

오류

| 상태 | 언제                                                         |
| ---- | ------------------------------------------------------------ |
| 400  | `displayName`이 비어 있거나 50자를 넘음, 또는 잘못된 `language` |
| 401  | 인증 토큰 없음 또는 만료                                     |
| 404  | 존재하지 않는 회원                                           |

## 3. 가족 응답의 `displayName` 노출 범위

| 응답 DTO               | 관련 API                                                                                                      | `displayName` 대상                                                                 |
| ---------------------- | ------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------- |
| `ConnectionResDto`     | `GET /v1/connections`, `POST /v1/connections/invites/{code}/accept`, `PATCH /v1/connections/{connectionId}`   | 연결된 상대(`counterpartMemberId`)의 표시 이름                                     |
| `SharedPostResDto`     | `POST /v1/shares`, `PUT /v1/shares/{postId}/image`, `PUT /v1/shares/{postId}/targets`, `PATCH /v1/shares/{postId}`, `GET /v1/shares/{postId}`, `GET /v1/shares/sent`, `GET /v1/shares/received` | 글 작성자(`authorMemberId`)의 표시 이름                                            |
| `ParentQuestionResDto` | `POST /v1/parent-questions`, `POST /v1/parent-questions/{questionId}/answer`, `GET /v1/parent-questions/{questionId}`, `GET /v1/parent-questions/sent`, `GET /v1/parent-questions/received` | 질문 상대(보낸 질문은 `parentMemberId`, 받은 질문은 `askerMemberId`)의 표시 이름   |

- **일상 공유가 꺼진 경우 (`canShareDaily = false`)**: 연결 자체는 유지되므로 연결 목록과 질문 응답에서는 표시 이름을 계속 내려준다. 내 `canShareDaily`를 끄면 내 글이 상대에게 보이지 않고, 상대가 보낸 글은 그대로 보인다([소식 공유 허용](family-sharing.md)).
- **연결이 끊긴 경우**: 연결이 삭제되면 연결 목록과 공유 글에서 상대가 사라지며, 남아 있는 질문 조회·목록 응답에서는 상대의 `displayName`을 `null`로 내려주어 이름을 노출하지 않는다.
