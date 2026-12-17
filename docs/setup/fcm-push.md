# FCM 푸시 발송 준비 계획서

코드 밖에서 사람이 해야 하는 일을 정리한다. 결정 배경은 [ADR 0003](../adr/0003-push-notification-provider.md), 서버 작업은 #107.

서버는 FCM(Firebase Cloud Messaging) 하나로 Android와 iOS(APNs 경유) 푸시를 모두 발송한다. **`FCM_CREDENTIALS_BASE64`가 비어 있으면 서버는 정상 기동하되 실제 발송 대신 로그만 남기는 `LoggingPushSender`로 동작한다.**

## 1. 운영·개발 Firebase 프로젝트 분리

개발 테스트 푸시가 운영 기기로 나가거나 토큰이 섞이지 않도록 프로젝트를 나눈다.

| 환경 | 권장 프로젝트 이름 | 용도 |
|---|---|---|
| 개발 (`dev`) | `mom-is-here-dev` | 로컬·스테이징 테스트, 개발 빌드 앱 |
| 운영 (`prod`) | `mom-is-here-prod` | 실제 배포 서버, 스토어 배포 앱 |

- [ ] Firebase 콘솔에서 개발용·운영용 프로젝트를 각각 생성한다.
- [ ] 각 프로젝트에 Android 앱(패키지명)과 iOS 앱(번들 ID)을 등록한다.

## 2. iOS APNs 인증 키 등록 (필수)

FCM이 iOS 기기로 푸시를 전달하려면 Firebase 프로젝트에 Apple APNs 인증 키를 연결해야 한다.

- [ ] Apple Developer → Certificates, Identifiers & Profiles → Keys에서 APNs(Apple Push Notifications service) 권한이 있는 `.p8` 키를 발급한다.
- [ ] Firebase 콘솔 → 프로젝트 설정 → 클라우드 메시징 → Apple 앱 구성에 `.p8` 파일, Key ID, Team ID를 등록한다. (개발·운영 프로젝트 모두 등록)

## 3. 앱 팀에 설정 파일 전달

앱은 같은 Firebase 프로젝트의 설정 파일이 있어야 서버가 발송할 수 있는 푸시 토큰을 발급받는다.

- [ ] Android: Firebase 콘솔에서 `google-services.json`을 내려받아 앱 팀에 전달한다 (개발/운영 분리).
- [ ] iOS: Firebase 콘솔에서 `GoogleService-Info.plist`를 내려받아 앱 팀에 전달한다 (개발/운영 분리).

## 4. 서비스 계정 키 발급 및 서버 환경 변수 등록

- [ ] Firebase 콘솔 → 프로젝트 설정 → 서비스 계정 → **새 비공개 키 생성**으로 JSON 키 파일을 내려받는다.
- [ ] JSON 파일을 base64 한 줄로 인코딩한다.
  - macOS: `base64 -i firebase-service-account.json | tr -d '\n'`
  - Linux: `base64 -w 0 firebase-service-account.json`
- [ ] 원본 JSON 키 파일은 안전하게 보관하거나 삭제하고, git에 절대 커밋하지 않는다.
- [ ] 서버 `.env`에 아래 환경 변수를 설정한다.

| 변수 | 값 | 기본값 | 비밀 여부 |
|---|---|---|---|
| `FCM_CREDENTIALS_BASE64` | 서비스 계정 키 JSON의 base64 문자열 | 없음 (`LoggingPushSender` 사용) | **비밀** |
| `FCM_MAX_RETRIES` | 일시 오류(`UNAVAILABLE`·`INTERNAL`) 재시도 횟수 | `2` | |

## 5. 동작 확인

- [ ] 서버 기동 로그에서 `Initialized FcmPushSender with FirebaseApp 'mom-is-here-fcm'` 확인 (`FCM_CREDENTIALS_BASE64`가 비어 있으면 `using LoggingPushSender` 로그가 찍힌다).
- [ ] 앱에서 `POST /v1/notifications/device-token`으로 토큰을 등록한 뒤 실제 알림(잔소리·질문 등)이 기기에 도착하는지 Android·iOS 각각 확인한다.
- [ ] 앱 삭제 후 발송 시 `UNREGISTERED` 응답과 함께 `device_token` 테이블에서 해당 토큰이 자동 삭제되는지 확인한다.
