# APNs VoIP 푸시 발송 준비 계획서

코드 밖에서 사람이 해야 하는 iOS PushKit(VoIP) 푸시 준비 작업을 정리한다 (이슈 #149).

서버는 Android 안부 전화에는 기존 FCM(high-priority data-only)을 쓰고, iOS 안부 전화에는 Apple APNs HTTP/2 VoIP 푸시를 직접 보낸다. **`APNS_KEY_ID`, `APNS_TEAM_ID`, `APNS_AUTH_KEY_BASE64` 중 하나라도 비어 있으면 서버는 정상 기동하되 실제 발송 대신 로그만 남기는 `LoggingVoipPushSender`로 동작한다.**

## 1. Apple Developer APNs 인증 키(`.p8`) 발급

기존 FCM 설정([docs/setup/fcm-push.md](fcm-push.md))이나 Sign in with Apple용 키와 같은 팀의 APNs `.p8` 키를 재사용하거나 새로 발급할 수 있다.

- [ ] Apple Developer → Certificates, Identifiers & Profiles → Keys에서 **Apple Push Notifications service (APNs)** 권한이 켜진 `.p8` 키를 발급한다.
- [ ] Key ID(10자리)와 Apple Developer Team ID(10자리)를 기록한다.
- [ ] `.p8` 파일은 한 번만 내려받을 수 있으므로 안전하게 보관하고, git에 절대 커밋하지 않는다.

## 2. `.p8` 키를 base64 한 줄로 인코딩

- [ ] 내려받은 `.p8` 파일을 base64 한 줄로 인코딩한다.
  - macOS: `base64 -i AuthKey_XXXXXXXXXX.p8 | tr -d '\n'`
  - Linux: `base64 -w 0 AuthKey_XXXXXXXXXX.p8`

## 3. 서버 환경 변수 등록

서버 `.env`에 아래 환경 변수를 설정한다.

| 변수 | 값 | 기본값 | 비밀 여부 |
|---|---|---|---|
| `APNS_KEY_ID` | Apple APNs 키 ID (10자리) | 없음 (`LoggingVoipPushSender` 사용) | |
| `APNS_TEAM_ID` | Apple Developer Team ID (10자리) | 없음 (`LoggingVoipPushSender` 사용) | |
| `APNS_AUTH_KEY_BASE64` | `.p8` 키 파일 전체의 base64 문자열 | 없음 (`LoggingVoipPushSender` 사용) | **비밀** |
| `APNS_VOIP_TOPIC` | iOS PushKit VoIP 토픽(`<bundleId>.voip`) | `com.cklob.momishere.voip` | |
| `APNS_PRODUCTION` | `true`: `api.push.apple.com`, `false`: `api.sandbox.push.apple.com` | `false` | |

> 개발 빌드(Xcode 디버그/개발 프로비저닝) 앱은 `APNS_PRODUCTION=false`(sandbox), TestFlight·App Store 빌드 앱은 `APNS_PRODUCTION=true`(production)로 맞춰야 한다.

## 4. 앱 연동 및 동작 확인

- [ ] iOS 앱에 `Background Modes (Voice over IP)`와 PushKit·CallKit이 설정되어 있고, 발급받은 VoIP 토큰을 `POST /v1/notifications/device-tokens`에 `platform: "IOS_VOIP"`로 등록한다.
- [ ] 서버 기동 로그에서 `Initialized ApnsVoipPushSender (topic='...', production=...)`를 확인한다 (값이 비어 있으면 `using LoggingVoipPushSender` 로그가 출력된다).
- [ ] 안부 전화 발송 시 iOS 기기에서 CallKit 수신 화면이 뜨고, 만료된 토큰(APNs `410` / `BadDeviceToken`)은 `device_token` 테이블에서 자동 삭제되는지 확인한다.
