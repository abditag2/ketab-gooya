#!/bin/sh
# Runs the quick text tests (no models, no phone). More: scripts/test.sh '*VoiceTest*'
cd "$(dirname "$0")/.." || exit 1
set -- "${1:-*TextTest*}"
exec "${GRADLE:-./gradlew}" --console=plain :app:testDebugUnitTest --tests "$1"
