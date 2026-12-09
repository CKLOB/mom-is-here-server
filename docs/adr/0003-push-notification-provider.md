# 0003. 푸시 발송 수단

- 상태: 제안
- 날짜: 2026-12-08

## Context

맞춤형 잔소리(#13, `05-life-care.md` LIV-03)는 알림을 기기로 푸시해야 한다. 서버는 iOS와 Android 양쪽 클라이언트를 모두 지원해야 하고, 이 리포는 서버 API만 다룬다(`AGENTS.md`).

## Decision

- FCM(Firebase Cloud Messaging) 하나로 iOS·Android 푸시를 통합한다. APNs를 직접 연동하지 않는다. FCM이 내부적으로 APNs를 호출해 iOS까지 커버하므로 서버가 유지할 발송 경로가 하나로 줄어든다.
- 이번 PR은 발송 수단을 정하고 교체 가능한 `PushSender` 인터페이스와 디바이스 토큰 등록 API까지만 만든다. `firebase-admin` SDK로 실제 FCM 서버에 호출하는 구현은 넣지 않는다 — 서비스 계정 키 같은 실제 자격 증명이 이 환경에 없고, 자동화가 자격 증명을 만들어 낼 수는 없다.
- 지금은 로그만 남기는 `LoggingPushSender`를 기본 구현으로 둔다. 실제 자격 증명이 준비되면 `FcmPushSender`를 추가하고 빈을 교체한다.

## Consequences

- `PushSender`를 구현하는 새 빈을 등록하면 실제 발송으로 바로 바뀐다. 기존 호출부(`NotificationService`)는 바꿀 필요가 없다.
- 실 기기로 푸시가 나가는지는 `FcmPushSender`가 추가되기 전까지 확인할 수 없다.
