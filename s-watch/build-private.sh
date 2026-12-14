#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
SDK_ZIP="${1:-}"
if [[ -x /usr/lib/jvm/java-17-openjdk-amd64/bin/java ]]; then
  export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
  export PATH="$JAVA_HOME/bin:$PATH"
fi
mkdir -p app/libs
if [[ -n "$SDK_ZIP" ]]; then
  if [[ ! -f "$SDK_ZIP" ]]; then echo "SDK ZIP not found: $SDK_ZIP" >&2; exit 1; fi
  unzip -p "$SDK_ZIP" 1.4.1/libs/samsung-health-sensor-api-1.4.1.aar > app/libs/samsung-health-sensor-api.aar
elif [[ -f app/libs/samsung-health-sensor-api-1.4.1.aar ]]; then
  cp app/libs/samsung-health-sensor-api-1.4.1.aar app/libs/samsung-health-sensor-api.aar
fi
test -s app/libs/samsung-health-sensor-api.aar || { echo "Upload Samsung AAR into s-watch/app/libs first" >&2; exit 1; }
unzip -tq app/libs/samsung-health-sensor-api.aar
export ANDROID_HOME="${ANDROID_HOME:-$HOME/.local/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
SDKMANAGER="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$SDKMANAGER" ]]; then
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  T=$(mktemp -d)
  curl -fL --retry 3 https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip -o "$T/tools.zip"
  unzip -q "$T/tools.zip" -d "$T"
  mv "$T/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  rm -rf "$T"
fi
if [[ ! -d "$ANDROID_HOME/platforms/android-37.1" || ! -d "$ANDROID_HOME/build-tools/37.0.0" ]]; then
  yes | "$SDKMANAGER" --licenses >/dev/null || true
  "$SDKMANAGER" 'platforms;android-37.1' 'build-tools;37.0.0'
fi
GRADLE="$HOME/.local/gradle-9.9.4/bin/gradle"
if [[ ! -x "$GRADLE" ]]; then
  mkdir -p "$HOME/.local"
  T=$(mktemp -d)
  curl -fL --retry 3 https://services.gradle.org/distributions/gradle-9.9.4-bin.zip -o "$T/gradle.zip"
  unzip -q "$T/gradle.zip" -d "$HOME/.local"
  rm -rf "$T"
fi
python3 - <<'PY'
import json,pathlib
root=pathlib.Path('app/src/main/assets')
root.mkdir(parents=True,exist_ok=True)
for name,content in json.loads(pathlib.Path('assets.json').read_text()).items():
    (root/name).write_text(content,encoding='utf-8')
PY
mkdir -p private-output
"$GRADLE" --no-daemon testDebugUnitTest :hubcore:test assembleDebug :app:assembleRelease
cp phone/build/outputs/apk/debug/phone-debug.apk private-output/S-v2.7-phone.apk 2>/dev/null || true

cp app/build/outputs/apk/release/app-release.apk private-output/S-v3.0-memory.apk
echo "APK: s-watch/private-output/S-v3.0-memory.apk"
