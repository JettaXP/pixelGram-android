#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
out=$PWD
work=$(mktemp -d)
cd "$work"
rev=7b03082ff07aa442bcbb09ea54b8c33b4fef7e6d
tag=v0.29.1.1817
mkdir rtc classes
curl -fsSL "https://codeload.github.com/TGX-Android/webrtc/tar.gz/$rev" | tar xz -C rtc --wildcards '*/rtc_base/java/src/*java' '*/sdk/android/api/*java' '*/sdk/android/src/java/*java' '*/LICENSE'
for f in NetworkPreference Priority VideoFrameBufferType; do
  curl -fsSL "https://raw.githubusercontent.com/TGX-Android/Telegram-X/$tag/thirdparty/WebRTC/src/java/org/webrtc/$f.java" -o "rtc/$f.java"
done
javac -source 11 -target 11 -cp "$ANDROID_HOME/platforms/android-37.1/android.jar:$(find ~/.gradle -name 'annotation-jvm*.jar' -print -quit)" -d classes $(find rtc -name '*.java')
jar cf "$out/webrtc.jar" -C classes .
