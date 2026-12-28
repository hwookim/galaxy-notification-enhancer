#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${KEYSTORE:?Set KEYSTORE}" "${PASSWORD_FILE:?Set PASSWORD_FILE}" "${1:?Provide release notes}"
tools="${ANDROID_HOME:?}/build-tools/34.0.0"
tag=v$(awk -F"'" '/^[[:space:]]*versionName /{print $2}' app/build.gradle)
[[ $tag =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]
[[ $(git remote get-url origin) =~ ^https://github.com/hwookim/galaxy-notification-filter(\.git)?$ ]]
git diff --quiet HEAD --
[[ -z $(git ls-files --others --exclude-standard -- app gradle .github scripts) ]]
target=$(git rev-parse HEAD)
existing=$(git ls-remote origin "refs/tags/$tag" "refs/heads/apk-$tag")
if [[ -n $existing ]]; then echo "Already exists: $tag" >&2; exit 1; fi
./gradlew --max-workers=4 testDebugUnitTest testReleaseUnitTest lintRelease assembleRelease
out=app/build/outputs/apk/release
file="Galaxy-Notification-Enhancer-$tag.apk"
"$tools/apksigner" sign --ks "$KEYSTORE" --ks-key-alias galaxy --ks-pass "file:$PASSWORD_FILE" \
    --out "$out/$file" "$out/app-release-unsigned.apk"
cert=f1dce7c3605c84a39be365d50f6ab5f0a7af8c07c752cc04b463e61ca61b595d
"$tools/apksigner" verify --print-certs "$out/$file" | grep -Fx "Signer #1 certificate SHA-256 digest: $cert"
sha=$(sha256sum "$out/$file" | cut -d' ' -f1)
printf '%s\n\nSHA-256: %s\n' "$1" "$sha" > "$out/notes.md"

# Keep signed binaries off main. Only the public APK, notes and workflow go to GitHub.
cat > "$out/publish.yml" <<YAML
name: Publish signed APK
on:
  push:
    branches: [apk-$tag]
permissions:
  contents: write
jobs:
  publish:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v6
        with:
          persist-credentials: false
      - env:
          GH_TOKEN: \${{ github.token }}
        run: |
          echo "$sha  $file" | sha256sum -c -
          gh release create "$tag" "$file" --repo hwookim/galaxy-notification-filter --target "$target" --prerelease --title "Galaxy Notification Enhancer $tag" --notes-file notes.md
YAML
workflow=$(git hash-object -w "$out/publish.yml")
binary=$(git hash-object -w "$out/$file")
notes=$(git hash-object -w "$out/notes.md")
workflows=$(printf '100644 blob %s\tpublish.yml\n' "$workflow" | git mktree)
github=$(printf '040000 tree %s\tworkflows\n' "$workflows" | git mktree)
tree=$(printf '040000 tree %s\t.github\n100644 blob %s\t%s\n100644 blob %s\tnotes.md\n' \
    "$github" "$binary" "$file" "$notes" | git mktree)
publish=$(git commit-tree "$tree" -m "Publish signed $tag from $target")
git push origin "$target:refs/heads/main"
git push origin "$publish:refs/heads/apk-$tag"
echo "$sha  $file"
