# Galaxy Notification Filter

Android 11 이상에서 Slack 앱(`com.Slack`)의 알림을 발신인 표시 이름으로 거릅니다. Kotlin과 Jetpack Compose로 작성했습니다. GitHub, Linear 두 규칙과 전체 필터가 처음부터 켜져 있습니다. 실기기에서 Slack 알림 형식과 동작을 확인해야 하는 테스트 버전입니다.

## Galaxy에서 설치하기

1. Galaxy에서 [v0.1.1 릴리스 APK](https://github.com/hwookim/galaxy-notification-filter/releases/download/v0.1.1/Galaxy-Notification-Filter-v0.1.1.apk)를 내려받아 엽니다. Play 프로텍트가 설치를 차단하면 설치를 중단하세요. 개발자 서명은 Google의 안전성 심사를 의미하지 않습니다.
2. 앱을 열어 **전체 필터링**을 잠시 끄고 **알림 접근 설정 열기**에서 Galaxy Notification Filter를 허용합니다. Android가 부여하는 접근 범위는 기기 알림 전체입니다. 앱은 Slack 이외의 패키지를 즉시 건너뜁니다. 기기 보안 정책이 설치나 접근을 제한할 수 있습니다.
3. 테스트용 Slack 알림을 받아 **알림 기록**에서 표시 이름과 알림 형식을 확인합니다. 이름이 정확하면 **발신인**에서 규칙을 조정하고 전체 필터링을 켭니다. 기록에서도 바로 추가할 수 있습니다.
4. 필터를 끄면 삭제 요청만 중단됩니다. 감지까지 중단하려면 알림 접근 권한을 해제합니다. **기록 삭제**는 오늘 집계도 초기화합니다.

릴리스 APK와 디버그 APK는 서명이 다릅니다. 각 GitHub 호스팅 실행에서 디버그 서명 키가 달라질 수 있습니다. 서명이 다르면 이전 앱을 제거해야 설치되며 로컬 규칙과 기록도 사라집니다.

## 개인정보 처리 방침과 권한 사용 목적

알림 접근 권한은 기기에 게시된 Slack 알림의 발신인을 확인하고 차단 규칙에 해당하는 알림을 제거하기 위해 사용합니다. 외부 전송이나 제3자 제공은 없습니다. 앱 데이터를 지우거나 앱을 삭제하면 규칙과 기록도 삭제됩니다. 권한 해제는 기존 기록을 삭제하지 않습니다.

- 알림의 `EXTRA_MESSAGES` 배열에서 각 메시지의 `senderPerson.name`을 읽습니다. 제목, 본문, 대화방 이름에서 발신인을 추측하지 않습니다. Slack이 구조화된 이름을 제공하지 않으면 차단할 수 없습니다.
- 앞뒤 공백과 대소문자를 무시하고 전체 이름을 비교합니다. 같은 표시 이름은 구분할 수 없습니다. 확인된 모든 발신인이 활성 규칙과 일치하고 삭제 가능한 경우에만 해당 알림 키의 삭제를 요청합니다. 그룹 요약, 일부라도 식별에 실패한 알림, 허용 발신인이 섞인 알림은 남깁니다.
- Android가 게시한 후 처리하므로 소리, 진동, 팝업이 먼저 발생할 수 있습니다. 기록과 오늘 집계는 삭제 요청 기준이며 동일 알림의 갱신도 별도 이벤트가 될 수 있습니다. 무음 처리나 대체 알림 발송은 하지 않습니다.
- 서버, Slack API, 로그인, 인터넷 권한을 사용하지 않습니다. PC와 Slack 설정을 변경하지 않습니다. 기기 내부 SharedPreferences에 규칙, 설정, 오늘 집계, 최근 200건의 시각·발신인·식별 상태·형식·판정만 저장합니다. 메시지 본문은 저장하지 않습니다.

## 실기기 확인 순서

실제 회사 정보가 없는 테스트 공간에서 진행합니다. Slack의 모바일 알림 전송 지연을 고려해 필터를 끈 상태에서 먼저 수신 여부를 확인합니다.

| 조건 | 확인할 결과 |
| --- | --- |
| GitHub, Linear 각각 단독 수신 | 표시 이름 식별, 차단 기록, 알림창에서 제거 |
| 동료가 본문에 GitHub 또는 Linear 언급 | 동료 알림 유지 |
| 동료와 차단 대상이 함께 표시됨 | 혼합 알림과 그룹 요약 유지 |
| 규칙 비활성화, 수정, 삭제 및 전체 끄기 | 해당 알림 유지 |
| 앱 다시 열기 및 기기 재부팅 | 규칙·설정 유지, 새 알림 감지 |
| 화면 켜짐, 잠금 화면, PC 동시 사용 | 소리·진동·팝업·PC 수신을 각각 기록하고 필터를 끈 경우와 비교 |

식별 실패가 발생하면 기기와 One UI, Slack 버전, DM/채널 구분, 앱에 표시된 형식 및 판정만 공유합니다. 실명, 메시지, 원본 알림 덤프를 이슈나 Git에 올리지 않습니다.

## 개발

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
  --out Galaxy-Notification-Filter.apk app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/apksigner" verify --print-certs Galaxy-Notification-Filter.apk
```
