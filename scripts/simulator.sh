#!/usr/bin/env bash
# Opens the simulated phone in a window. The app is already installed in it.
export ANDROID_SDK_ROOT=$HOME/Android/Sdk ANDROID_AVD_HOME=$HOME/Android/avd
exec "$ANDROID_SDK_ROOT/emulator/emulator" -avd ketab -no-boot-anim -no-snapshot -gpu swiftshader_indirect -no-metrics "$@"
