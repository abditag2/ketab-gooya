#!/usr/bin/env bash
# Puts ONNX Runtime in ios/Core/Frameworks, for iPhone, simulator and Mac. Run once before building; needs a Mac.
#
# It is the version the Android app uses, from Microsoft's own package on nuget.org: the Swift package and the download
# server that ONNX Runtime's documents name for iOS were both gone when this was written (December 2026). The package
# is checked against the SHA-512 that nuget.org publishes for it.
set -euo pipefail
cd "$(dirname "$0")/.."
version=1.32.0
sha512=7e3d8ff6ce68dace4cbf0c1d0e2085e1faf05d425e77580b875c1bd22802527a276ebbdfa07326005b5a8fd6ad8186c17e5710b44dc543acc6bffb3be45404b1
out=Core/Frameworks/onnxruntime.xcframework
[ -f "$out/version.txt" ] && [ "$(cat "$out/version.txt")" = "$version" ] && exit 0

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
curl -fL --retry 5 --retry-delay 3 -o "$tmp/ort.zip" "https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime/$version/microsoft.ml.onnxruntime.$version.nupkg"
echo "$sha512  $tmp/ort.zip" | shasum -a 512 -c -
unzip -q "$tmp/ort.zip" 'runtimes/ios/native/onnxruntime.xcframework.zip' 'runtimes/osx-arm64/native/libonnxruntime.dylib' 'build/native/include/*.h' LICENSE ThirdPartyNotices.txt -d "$tmp/pkg"
unzip -q "$tmp/pkg/runtimes/ios/native/onnxruntime.xcframework.zip" -d "$tmp/ios"

rm -rf "$out"
mkdir -p "$out"
cp -R "$tmp/ios/onnxruntime.xcframework/ios-arm64" "$tmp/ios/onnxruntime.xcframework/ios-arm64_x86_64-simulator" "$out/"
cp "$tmp/pkg/LICENSE" "$tmp/pkg/ThirdPartyNotices.txt" "$out/"

# The package has no framework for the Mac, only a library; the tests of ios/Core run on a Mac, so one is made of it.
mac="$out/macos-arm64/onnxruntime.framework"
mkdir -p "$mac/Versions/A/Headers" "$mac/Versions/A/Resources"
cp "$tmp/pkg/runtimes/osx-arm64/native/libonnxruntime.dylib" "$mac/Versions/A/onnxruntime"
cp "$tmp"/pkg/build/native/include/*.h "$mac/Versions/A/Headers/"
ln -s A "$mac/Versions/Current"
ln -s Versions/Current/onnxruntime "$mac/onnxruntime"
ln -s Versions/Current/Headers "$mac/Headers"
ln -s Versions/Current/Resources "$mac/Resources"
cat > "$mac/Versions/A/Resources/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleExecutable</key><string>onnxruntime</string>
<key>CFBundleIdentifier</key><string>com.microsoft.onnxruntime</string>
<key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
<key>CFBundleName</key><string>onnxruntime</string>
<key>CFBundlePackageType</key><string>FMWK</string>
<key>CFBundleShortVersionString</key><string>$version</string>
<key>CFBundleVersion</key><string>$version</string>
</dict></plist>
PLIST
install_name_tool -id @rpath/onnxruntime.framework/Versions/A/onnxruntime "$mac/Versions/A/onnxruntime" 2>/dev/null
# its name changed, so Microsoft's signature no longer holds; a Mac runs it with a local one
codesign --remove-signature "$mac/Versions/A/onnxruntime"
codesign --force --sign - --timestamp=none "$mac/Versions/A/onnxruntime"

library() {  # folder, architectures, extra keys
  echo "<dict><key>BinaryPath</key><string>onnxruntime.framework/$4onnxruntime</string><key>LibraryIdentifier</key><string>$1</string>"
  echo "<key>LibraryPath</key><string>onnxruntime.framework</string><key>SupportedArchitectures</key><array>$2</array>$3</dict>"
}
{
  echo '<?xml version="1.0" encoding="UTF-8"?>'
  echo '<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">'
  echo '<plist version="1.0"><dict><key>AvailableLibraries</key><array>'
  library ios-arm64 '<string>arm64</string>' '<key>SupportedPlatform</key><string>ios</string>' ''
  library ios-arm64_x86_64-simulator '<string>arm64</string><string>x86_64</string>' '<key>SupportedPlatform</key><string>ios</string><key>SupportedPlatformVariant</key><string>simulator</string>' ''
  library macos-arm64 '<string>arm64</string>' '<key>SupportedPlatform</key><string>macos</string>' 'Versions/A/'
  echo '</array><key>CFBundlePackageType</key><string>XFWK</string><key>XCFrameworkFormatVersion</key><string>1.0</string></dict></plist>'
} > "$out/Info.plist"
echo "$version" > "$out/version.txt"
echo "ONNX Runtime $version is in ios/$out"
