# 개발과 테스트

[처음으로](../README.md) · [사용 가이드](usage.md)

Kotlin과 Jetpack Compose로 작성한 Android 앱입니다.

## 로컬 빌드

JDK 17, Android SDK Platform 35, Build Tools 34.0.0 및 Platform Tools를 설치하고 ANDROID_HOME을 지정합니다.

```sh
./gradlew testDebugUnitTest assembleDebug
./gradlew lintDebug
```

APK 경로는 `app/build/outputs/apk/debug/app-debug.apk`입니다. 정책은 JUnit으로, 모의 Android 알림과 로컬 저장소, 홈 실행은 Robolectric으로 테스트합니다. GitHub Actions는 push, pull request, 수동 실행 시 테스트 후 APK를 업로드합니다.

## 릴리스 서명

동일한 패키지와 서명 키를 유지하고 업데이트마다 versionCode를 올립니다. 서명 키와 비밀번호는 Git에 올리지 않습니다. KEYSTORE와 PASSWORD_FILE에는 각각 비공개 PKCS12 파일과 비밀번호 파일 경로를 지정합니다.

```sh
./gradlew testReleaseUnitTest assembleRelease lintRelease
tools="$ANDROID_HOME/build-tools/34.0.0"
"$tools/apksigner" sign --ks "$KEYSTORE" --ks-key-alias galaxy --ks-pass "file:$PASSWORD_FILE" \
  --out Galaxy-Notification-Enhancer.apk app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/apksigner" verify --print-certs Galaxy-Notification-Enhancer.apk
```

## 실기기 확인 순서

실제 회사 정보가 없는 테스트 공간에서 진행합니다. Slack의 모바일 알림 전송 지연을 고려해 필터를 끈 상태에서 먼저 수신 여부를 확인합니다.

| 조건 | 확인할 결과 |
| --- | --- |
| 임의 앱의 제목·본문을 조합한 규칙 | 선택한 앱에서 두 조건이 맞을 때만 적용 |
| 앱 전체 차단과 특정 제목 허용 | 허용 제목은 유지, 나머지는 삭제 요청 |
| 원본 알림 삭제 또는 분석 끄기 | 새 규칙의 반복 중지, 자체 알림 재처리 없음 |
| 같은 발신인의 등록 그룹 멘션, 개인 멘션, 둘을 합친 멘션 | 등록 그룹만 멘션한 알림에만 그룹 차단 적용 |
| GitHub 앱에서 등록 계정과 다른 계정의 리뷰 댓글 수신 | 등록한 계정만 차단하고 Slack 규칙은 유지 |
| 같은 사람이 등록 채널, 다른 채널, DM에서 각각 전송 | 기록의 채널명 확인 후 등록 채널만 차단하고 해당 채널의 반복 알림 제외 |
| 차단 목록에 등록한 Slack GitHub, Linear 각각 단독 수신 | 표시 이름 식별, 차단 기록, 알림창에서 제거 |
| 동료가 본문에 GitHub 또는 Linear 언급 | 동료 알림 유지 |
| 동료와 차단 대상이 함께 표시됨 | 혼합 알림과 그룹 요약 유지 |
| 규칙 비활성화, 수정, 삭제 및 전체 끄기 | 해당 알림 유지 |
| 앱 다시 열기 및 기기 재부팅 | 규칙·설정 유지, 새 알림 감지 |
| 화면 켜짐, 잠금 화면, PC 동시 사용 | 소리·진동·팝업·PC 수신을 각각 기록하고 필터를 끈 경우와 비교 |

식별 실패가 발생하면 기기와 One UI, Slack 버전, DM/채널 구분, 앱에 표시된 형식 및 판정만 공유합니다. 실명, 메시지, 원본 알림 덤프를 이슈나 Git에 올리지 않습니다.
