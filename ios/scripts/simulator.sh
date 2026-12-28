#!/usr/bin/env bash
# Prints the id of an iPhone simulator that this Xcode can run: the first one of the newest iOS it knows.
set -euo pipefail
sdk=$(xcrun --sdk iphonesimulator --show-sdk-version)
xcrun simctl list devices available -j | python3 -c '
import json, sys
sdk = [int(x) for x in sys.argv[1].split(".")]
runtimes = json.load(sys.stdin)["devices"]
version = lambda name: [int(x) for x in name.split("iOS-")[-1].split("-") if x.isdigit()]
for name in sorted((r for r in runtimes if "iOS-" in r and version(r)[:2] <= sdk[:2]), key=version, reverse=True):
    phones = [d for d in runtimes[name] if d["name"].startswith("iPhone")]
    if phones:
        print(phones[0]["udid"])
        break
else:
    sys.exit("no iPhone simulator for iOS " + sys.argv[1])
' "$sdk"
