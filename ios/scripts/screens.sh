#!/usr/bin/env bash
# Runs the app in an iPhone simulator, walks through its screens and keeps a picture of each in ios/build/screens.
set -euo pipefail
cd "$(dirname "$0")/.."
xcodegen generate --quiet
device=$(scripts/simulator.sh)
echo "simulator: $(xcrun simctl list devices available | grep "$device")"
rm -rf build/screens build/screens.xcresult
mkdir -p build/screens
if ! TEST_RUNNER_KETAB_SHOTS="$PWD/build/screens" xcodebuild test -project KetabGooya.xcodeproj -scheme KetabGooya \
  -destination "id=$device" -derivedDataPath build/derived -resultBundlePath build/screens.xcresult > build/screens.log 2>&1; then
  grep -E "error:|ld: |XCTAssert|failed|Test Case" build/screens.log | sort -u | head -80 || true
  tail -n 30 build/screens.log
  exit 1
fi
grep -E "Test Case|Executed" build/screens.log || true
ls build/screens
