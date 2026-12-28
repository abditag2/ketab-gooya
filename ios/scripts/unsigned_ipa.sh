#!/usr/bin/env bash
# Builds the app for iPhones without signing it and packs it as ios/build/KetabGooya-unsigned.ipa.
# iOS installs only signed apps: whoever installs this file signs it first, with their own Apple ID (docs/IOS.md).
set -euo pipefail
cd "$(dirname "$0")/.."
xcodegen generate --quiet
rm -rf build/KetabGooya.xcarchive build/Payload build/KetabGooya-unsigned.ipa
mkdir -p build
if ! xcodebuild archive -project KetabGooya.xcodeproj -scheme KetabGooya -configuration Release \
  -destination 'generic/platform=iOS' -archivePath build/KetabGooya.xcarchive -derivedDataPath build/derived \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" > build/archive.log 2>&1; then
  grep -E "error:|warning: unable|ld: " build/archive.log | sort -u | head -60 || true
  tail -n 30 build/archive.log
  exit 1
fi
mkdir build/Payload
cp -R build/KetabGooya.xcarchive/Products/Applications/KetabGooya.app build/Payload/
(cd build && zip -qry KetabGooya-unsigned.ipa Payload)
rm -rf build/Payload
# what is inside, for whoever reads the log
app=build/KetabGooya.xcarchive/Products/Applications/KetabGooya.app
ls "$app" "$app/models" | head -60
lipo -info "$app/KetabGooya"
du -sh "$app" build/KetabGooya-unsigned.ipa
