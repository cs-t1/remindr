#!/usr/bin/env bash
set -euo pipefail

avd_name="${REMINDR_AVD:-remindr}"
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
mkdir -p "$ANDROID_AVD_HOME"

avdmanager="$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
if [ ! -x "$avdmanager" ]; then
  avdmanager="$(find "$ANDROID_HOME/cmdline-tools" -name avdmanager -type f | head -n1)"
fi

if ! "$ANDROID_HOME/emulator/emulator" -list-avds | grep -qx "$avd_name"; then
  echo no | "$avdmanager" create avd --force --name "$avd_name" --package "$SYSTEM_IMAGE" --device pixel_8
  printf 'hw.keyboard=yes\nhw.gpu.enabled=yes\nhw.gpu.mode=auto\n' >> "$ANDROID_AVD_HOME/$avd_name.avd/config.ini"
fi

exec "$ANDROID_HOME/emulator/emulator" -avd "$avd_name" -no-snapshot-save "$@"
