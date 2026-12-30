## Android 앱 배포

다음 릴리스부터 `app/build.gradle`의 release용 `app_name`을 `Notification Enhancer`로 설정한다. 프로젝트 이름은 `Galaxy Notification Enhancer`로 유지한다.

사용자가 요청한 앱 변경을 마치면 매번 별도 확인 없이 기존 서명으로 GitHub 테스트 릴리스까지 게시한다. 사용자가 배포를 제외하거나 검토만 요청하면 그 지시를 따른다. 문서만 수정할 때는 새 APK가 필요 없다.

1. app/build.gradle의 versionCode와 versionName을 올리고 README의 다운로드 링크와 변경된 사용법을 갱신한다. 작업 범위의 소스만 커밋한다.
2. 클라우드에서는 `source /workspace/tools/activate`로 환경을 준비한다. 기존 PKCS12 파일과 암호 파일의 경로를 KEYSTORE, PASSWORD_FILE로 지정한다. 비밀값이나 키 파일을 출력하거나 커밋하지 않는다. 기존 키가 없으면 임의로 교체하지 않는다.
3. `scripts/release.sh '한국어 변경 요약'`을 실행한다. 테스트, Lint, 빌드, 서명 검증을 거쳐 main과 전용 배포 브랜치에 푸시한다.
4. GitHub Actions의 게시 결과를 확인한다. 공개 링크에서 APK를 내려받아 서명과 로컬 원본 일치를 검증한 뒤 휴대폰용 직접 다운로드 링크를 제공한다. 실패한 실행은 원인을 확인하고 기존 태그나 릴리스를 덮어쓰지 않는다.
