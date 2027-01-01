#!/usr/bin/env bash
# Makes a release of one chosen commit of main:  scripts/release.sh 0.2.0 [COMMIT]     (without COMMIT: the newest of main)
# It tests, builds and signs exactly that commit, and leaves a DRAFT release on GitHub. Nothing is public until you press Publish there.
#   scripts/release.sh --try 0.2.0 [COMMIT]    only builds and checks; any commit; GitHub is not touched
# Needs KETAB_KEY (see CONTRIBUTING.md), the Android SDK, the models (scripts/fetch_models.sh) and, for the draft, the GitHub tool `gh`.
set -euo pipefail
cd "$(dirname "$0")/.."
stop() { echo "$*" >&2; exit 1; }
try=; [ "${1:-}" = --try ] && { try=1; shift; }
version=${1:-}; tag=v$version
[[ $version =~ ^(0|[1-9][0-9]*)\.[0-9]{1,2}\.[0-9]{1,2}$ ]] || stop "usage: scripts/release.sh [--try] 0.2.0 [COMMIT]"
[ -f "${KETAB_KEY:-}" ] || stop "KETAB_KEY must name the file of the signing key"
git fetch -q --tags origin
commit=$(git rev-parse --verify "${2:-origin/main}^{commit}")
last=$(git describe --tags --abbrev=0 --match 'v*' "$commit")

if [ -z "$try" ]; then
  git merge-base --is-ancestor "$commit" origin/main || stop "${commit:0:7} is not on main"
  [ -z "$(git tag -l "$tag")" ] || stop "$tag exists"
  [ "$(printf '%s\n' "${last#v}" "$version" | sort -V | tail -1)" = "$version" ] || stop "$version is not newer than $last"
  gh release view "$tag" >/dev/null 2>&1 && stop "GitHub has a release or draft $tag"
  runs=$(gh run list --workflow test.yml --commit "$commit" --json conclusion --jq '.[].conclusion')
  grep -qx success <<<"$runs" || stop "the checks on GitHub did not pass for ${commit:0:7}"
fi

out=$PWD/build/release/$version; rm -rf "$out"; mkdir -p "$out"
# the notes: the titles of the pull requests that were merged since the last release
for n in $(git log --first-parent --merges --format=%s "$last..$commit" | sed -n 's/^Merge pull request #\([0-9]*\) .*/\1/p'); do
  echo "- $(gh pr view "$n" --json title --jq .title 2>/dev/null || echo "Pull request") (#$n)"
done > "$out/notes.md"
[ -s "$out/notes.md" ] || stop "no pull request was merged between $last and ${commit:0:7}"
echo "== $version from $(git log -1 --format='%h %s' "$commit")"; echo "== since $last:"; cat "$out/notes.md"

# a clean copy of the commit, so that nothing unfinished in this folder gets in
copy=$(mktemp -d "${TMPDIR:-/tmp}/ketab-release.XXXX")
trap 'git worktree remove --force "$copy" 2>/dev/null || true' EXIT
git worktree add -q --detach "$copy" "$commit"
models=app/src/main/assets/models
cp -n "$models"/* "$copy/$models"/ 2>/dev/null || true  # -n: files that belong to the commit stay as they are
[ -f local.properties ] && cp local.properties "$copy/"
cd "$copy"
scripts/fetch_models.sh
grep -q appVersion app/build.gradle.kts || stop "this commit is from before scripts/release.sh"
"${GRADLE:-./gradlew}" --console=plain -q -PappVersion="$version" testDebugUnitTest :app:assembleRelease :app:bundleRelease

apk=$out/ketab-gooya.apk  # the same name in every release: the website links to .../releases/latest/download/ketab-gooya.apk, which GitHub always answers with the newest
cp app/build/outputs/apk/release/app-arm64-v8a-release.apk "$apk"
cp app/build/outputs/bundle/release/app-release.aab "$out/ketab-gooya-$version.aab"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}; tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
[ -n "${JAVA_HOME:-}" ] && PATH=$JAVA_HOME/bin:$PATH
"$tools/apksigner" verify "$apk" || stop "the APK is not signed"
"$tools/aapt2" dump badging "$apk" | grep "versionName='$version'" >/dev/null || stop "the APK has another version"
"$tools/aapt2" dump permissions "$apk" | grep -E 'NETWORK_STATE|LOCATION|CONTACTS|READ_|AD_ID' && stop "the app asks for more than it needs"
"$tools/aapt2" dump xmltree --file AndroidManifest.xml "$apk" | grep -i telemetry && stop "the APK starts a library's telemetry"
(cd "$out" && sha256sum ketab-gooya.apk > ketab-gooya.apk.sha256)
ls -lh "$out"

if [ -z "$try" ]; then
  gh release create "$tag" --draft --target "$commit" --title "$version" --notes-file "$out/notes.md" "$apk" "$apk.sha256"
  echo "This is a draft. Try the APK on a phone, then press Publish on that page; only then the tag is made."
fi
