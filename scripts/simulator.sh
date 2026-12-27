#!/usr/bin/env bash
# Opens the simulated phone in a window. Make one first: `avdmanager create avd -n ketab -k 'system-images;android-34;google_apis;x86_64'`.
# Without a window, for tests: scripts/simulator.sh -no-window -no-audio
export ANDROID_SDK_ROOT=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}
[ -d "$HOME/Android/avd" ] && export ANDROID_AVD_HOME=${ANDROID_AVD_HOME:-$HOME/Android/avd}
exec "$ANDROID_SDK_ROOT/emulator/emulator" -avd "${AVD:-ketab}" -no-boot-anim -no-snapshot -gpu swiftshader_indirect -no-metrics "$@"
