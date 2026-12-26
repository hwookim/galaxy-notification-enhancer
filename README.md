# Galaxy Notification Filter

Android 11 이상에서 Slack(`com.Slack`)과 GitHub(`com.github.android`) 앱의 알림을 발신인별로 거릅니다. Kotlin과 Jetpack Compose로 작성했습니다. 전체 필터와 Slack의 GitHub, Linear 규칙은 기본으로 켜져 있습니다. GitHub 앱의 차단 목록은 비어 있습니다. 실기기에서 Slack과 GitHub 알림 형식과 동작을 확인해야 하는 테스트 버전입니다.

## Galaxy에서 설치하기

1. Galaxy에서 [v0.4.0 릴리스 APK](https://github.com/hwookim/galaxy-notification-filter/releases/download/v0.4.0/Galaxy-Notification-Filter-v0.4.0.apk)를 내려받아 엽니다. Play 프로텍트가 설치를 차단하면 설치를 중단하세요. 개발자 서명은 Google의 안전성 심사를 의미하지 않습니다.
2. 처음 실행하면 **알림 접근 필요 → 설정 열기**에서 Galaxy Notification Filter를 허용합니다. 이미 v0.1.1~v0.3.1 릴리스가 설치돼 있다면 삭제하지 않고 업데이트하세요.
3. 홈 상단에서 필터링을 켜거나 끕니다. **차단 목록**의 +로 이름을 추가하고, 이름을 눌러 수정하거나 삭제합니다. 각 이름 옆 스위치로 해당 규칙만 끌 수 있습니다.
4. **최근 알림**에서 알림을 눌러 상세 정보와 발신인별 차단 메뉴를 확인합니다. **전체 보기**에서 날짜별 기록을 확인하거나 허용·차단으로 필터링합니다. 기록 화면의 **⋮ → 기록 삭제**는 오늘 집계도 초기화합니다.
5. **⋮ → 화면 모드**에서 시스템 설정, 라이트 모드, 다크 모드를 선택합니다. 필터를 끄면 삭제 요청만 중단됩니다. 감지까지 중단하려면 **⋮ → 알림 접근 설정**에서 권한을 해제합니다.

릴리스 APK와 디버그 APK는 서명이 다릅니다. 각 GitHub 호스팅 실행에서 디버그 서명 키가 달라질 수 있습니다. 서명이 다르면 이전 앱을 제거해야 설치되며 로컬 규칙과 기록도 사라집니다.

## GitHub 앱 알림

**차단 목록 → GitHub → +**에서 계정을 입력합니다. 예를 들어 `@example-bot`과 `example-bot`은 같은 계정입니다. 최근 알림에서 발신인을 눌러 **차단 목록에 추가**해도 됩니다. 이전 버전의 규칙과 기록은 Slack에만 적용됩니다. Slack의 GitHub 봇과 GitHub 앱 계정은 서로 독립적입니다.

GitHub 알림 제목이 `@계정 wrote a review comment on your pull request`처럼 알려진 영어 활동 문구로 시작할 때 계정을 읽습니다. 알림 본문은 검색하지 않습니다. 묶음, 서로 다른 발신인, 알 수 없는 형식과 다른 언어의 제목은 허용합니다. Android 그룹 요약은 기록에서 제외합니다. GitHub 앱과 Slack 앱의 실제 버전 및 알림 설정에 따라 표시 형식이 다를 수 있습니다.

## 그룹 멘션 필터 (실험 기능)

**⋮ → 그룹 멘션**에서 본인이 속한 Slack 사용자 그룹 핸들(예: `@team`)을 입력하고 **저장**합니다. 처음에는 목록이 비어 있습니다. 등록한 그룹을 모두 삭제하고 저장하면 그룹 필터가 꺼집니다. Slack에 로그인하거나 그룹 소속을 조회하지 않습니다.

- 전체 필터가 켜져 있고 그룹을 등록한 경우에만 기기에서 메시지의 멘션 표기를 확인합니다. 본문은 기록하지 않습니다.
- Slack이 그룹 대화라고 표시한 MessagingStyle 알림에서 모든 메시지가 등록한 `@그룹` 또는 `<!subteam^S123|@그룹>`으로 시작하고 다른 멘션이 보이지 않을 때 삭제를 요청합니다. 기록 상세에 **그룹 멘션**으로 표시됩니다.
- 직접 멘션, DM, 그룹 대화 여부가 불분명한 알림, 다른 메시지가 섞인 묶음은 그룹 규칙으로 차단하지 않습니다. 별도로 등록한 발신인 차단은 그대로 적용됩니다.
- 알림에 표시된 텍스트만으로는 실제 멘션 여부를 보장할 수 없습니다. 같은 이름의 사용자나 일반 텍스트를 오인할 수 있으며 Slack에서 이름을 생략하거나 다른 형식으로 표시하면 감지하지 못합니다. 모든 워크스페이스에 공통으로 적용됩니다.

## 개인정보 처리 방침과 권한 사용 목적

알림 접근 권한은 기기에 게시된 Slack 및 GitHub 알림의 발신인을 확인하고 차단 규칙에 해당하는 알림을 제거하기 위해 사용합니다. 외부 전송이나 제3자 제공은 없습니다. 앱 데이터를 지우거나 앱을 삭제하면 규칙과 기록도 삭제됩니다. 권한 해제는 기존 기록을 삭제하지 않습니다.

- Slack 알림의 `EXTRA_MESSAGES` 배열에서 각 메시지의 `senderPerson.name`을 읽습니다. 제목, 본문, 대화방 이름에서 발신인을 추측하지 않습니다. Slack이 구조화된 이름을 제공하지 않으면 차단할 수 없습니다.
- 앞뒤 공백과 대소문자를 무시하고 전체 이름을 비교합니다. 끝의 (봇)과 (Bot)은 기본 이름으로도 비교합니다. 예를 들어 GitHub 규칙으로 GitHub(봇)을 차단합니다. 별도 봇 규칙이 있으면 비활성화 상태까지 우선 적용합니다. 그룹 요약은 기록에서 제외합니다. 같은 표시 이름은 구분할 수 없습니다. 발신인 규칙은 확인된 모든 발신인이 활성 규칙과 일치하고 삭제 가능한 경우에만 해당 알림 키의 삭제를 요청합니다. 그룹 요약과 일부라도 발신인 식별에 실패한 알림은 남깁니다.
- Android가 게시한 후 처리하므로 소리, 진동, 팝업이 먼저 발생할 수 있습니다. 기록과 오늘 집계는 삭제 요청 기준이며 동일 알림의 갱신도 별도 이벤트가 될 수 있습니다. 무음 처리나 대체 알림 발송은 하지 않습니다.
- 서버, Slack 및 GitHub API, 로그인, 인터넷 권한을 사용하지 않습니다. PC와 Slack 설정을 변경하지 않습니다. 기기 내부 SharedPreferences에 규칙, 설정, 오늘 집계, 최근 200건의 시각·앱·발신인·식별 상태·형식·판정만 저장합니다. 알림 제목 원문과 메시지 본문은 저장하지 않습니다.

## 실기기 확인 순서

실제 회사 정보가 없는 테스트 공간에서 진행합니다. Slack의 모바일 알림 전송 지연을 고려해 필터를 끈 상태에서 먼저 수신 여부를 확인합니다.

| 조건 | 확인할 결과 |
| --- | --- |
| 같은 발신인의 등록 그룹 멘션, 개인 멘션, 둘을 합친 멘션 | 등록 그룹만 멘션한 알림에만 그룹 차단 적용 |
| GitHub 앱에서 등록 계정과 다른 계정의 리뷰 댓글 수신 | 등록한 계정만 차단하고 Slack 규칙은 유지 |
| Slack GitHub, Linear 각각 단독 수신 | 표시 이름 식별, 차단 기록, 알림창에서 제거 |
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
