#!/usr/bin/env bash
# The tests of ios/Core in an iPhone simulator, with the real models. On a Mac with Apple silicon,
# `cd ios/Core && swift test` does the same without a simulator. What the tests write goes to ios/build/out.
set -euo pipefail
cd "$(dirname "$0")/.."
device=$(scripts/simulator.sh)
echo "simulator: $(xcrun simctl list devices available | grep "$device")"
mkdir -p build/out
cd Core
scheme=$(xcodebuild -list -json 2>/dev/null | python3 -c '
import json, sys
names = json.load(sys.stdin)["workspace"]["schemes"]
print(next((n for n in names if n.endswith("-Package")), names[0]))')
if ! TEST_RUNNER_KETAB_NEED_MODELS=1 TEST_RUNNER_KETAB_OUT="$PWD/../build/out" xcodebuild test -scheme "$scheme" \
  -destination "id=$device" -derivedDataPath ../build/core > ../build/core.log 2>&1; then
  grep -E "error:|ld: |failed|Executed" ../build/core.log | sort -u | head -80 || true
  tail -n 30 ../build/core.log
  exit 1
fi
grep -E "Test Suite '.*Tests' (passed|failed)|Executed|real time|of speech|kbit" ../build/core.log || true
