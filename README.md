# Galaxy Notification Enhancer

최근에 받은 알림을 눌러 **차단·허용·반복** 규칙을 만드는 Android 앱입니다. 앱을 미리 등록할 필요가 없습니다.

## 설치

Android 11 이상에서 사용할 수 있습니다.

- [v0.7.0 테스트판](https://github.com/hwookim/galaxy-notification-enhancer/actions/workflows/android.yml?query=branch%3Amain) · 모든 앱을 지원합니다. GitHub 로그인 후 성공한 빌드의 **Artifacts**에서 ZIP을 받아 안에 있는 APK를 설치하세요.
- [v0.6.0 APK](https://github.com/hwookim/galaxy-notification-enhancer/releases/download/v0.6.0/Galaxy-Notification-Enhancer-v0.6.0.apk) · Slack과 GitHub만 지원합니다.

## 쇼핑 앱 광고 거르기 (v0.7.0)

1. **모든 앱에서 규칙 만들기 → 동의하고 분석 켜기**를 누르고 알림 접근을 허용하세요.
2. 광고가 도착하면 **최근 알림**에서 그 알림을 누르세요.
3. **본문 → 포함**을 고르고 `(광고)`만 남긴 뒤 **차단 → 규칙 저장**을 누르세요.

본문에 `(광고)`가 없는 배송 알림은 남습니다. 알림이 도착한 뒤 삭제하므로 소리나 진동이 먼저 날 수 있습니다.

## 개인정보 처리 방침과 권한 사용 목적

알림은 기기에서만 처리합니다. 최근 50건의 원문은 메모리에만 두고, 저장한 규칙과 기존 Slack·GitHub 기록은 기기에 보관합니다.

[사용 가이드](docs/usage.md) · [개인정보 처리방침](docs/privacy.md) · [개발과 테스트](docs/development.md) · [릴리스](https://github.com/hwookim/galaxy-notification-enhancer/releases)
