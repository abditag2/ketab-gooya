#!/usr/bin/env bash
# Runs the app in an iPhone simulator, walks through its screens and keeps a picture of each in ios/build/screens.
set -euo pipefail
cd "$(dirname "$0")/.."
xcodegen generate --quiet
device=$(scripts/simulator.sh)
echo "simulator: $(xcrun simctl list devices available | grep "$device")"
rm -rf build/screens
mkdir -p build/screens
dark=KetabGooyaUITests/ScreensTests/testTheDarkColours
run() {
  TEST_RUNNER_KETAB_SHOTS="$PWD/build/screens" xcodebuild "$@" -project KetabGooya.xcodeproj -scheme KetabGooya \
    -destination "id=$device" -derivedDataPath build/derived >> build/screens.log 2>&1
}
all() {
  : > build/screens.log
  xcrun simctl boot "$device" 2>/dev/null || true
  xcrun simctl ui "$device" appearance light
  run build-for-testing || return 1
  run test-without-building -skip-testing:$dark || return 1
  xcrun simctl ui "$device" appearance dark
  run test-without-building -only-testing:$dark
}
if ! all; then
  grep -E "error:|ld: |XCTAssert|failed|Test Case" build/screens.log | sort -u | head -80 || true
  tail -n 30 build/screens.log
  exit 1
fi
grep -E "Test Case|Executed" build/screens.log || true
ls build/screens
