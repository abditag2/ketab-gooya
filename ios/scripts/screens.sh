#!/usr/bin/env bash
# Runs the app in an iPhone simulator, walks through its screens and keeps a picture of each in ios/build/screens.
set -euo pipefail
cd "$(dirname "$0")/.."
xcodegen generate --quiet
# the first iPhone of the newest iOS that is installed
device=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
runtimes = json.load(sys.stdin)["devices"]
key = lambda name: [int(x) for x in name.split("iOS-")[-1].split("-") if x.isdigit()]
for name in sorted((r for r in runtimes if "iOS-" in r), key=key, reverse=True):
    phones = [d for d in runtimes[name] if d["name"].startswith("iPhone")]
    if phones:
        print(phones[0]["udid"])
        break
')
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
