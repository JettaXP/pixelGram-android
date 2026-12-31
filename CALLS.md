# Android calls

The Android build uses TDLib for signaling and the Telegram X fork of tgcalls for media. The workflow builds libtgcallsjni.so for arm64-v8a, armeabi-v7a and x86_64. Gradle also reads local binaries under calls-out.

Run from the repository root on x86_64 Linux with the Android SDK, NDK 28.2.13676358, Git, Perl, Make, CMake and Ninja installed.

```sh
export ANDROID_HOME=/path/to/android-sdk
bash native/calls/build.sh arm64-v8a
./gradlew :app:assembleDebug
```

A JVM test or an APK without the corresponding native library cannot establish a call. The native build fetches [Telegram X](https://github.com/TGX-Android/Telegram-X/tree/2258d6dbb5c2a163dd017a1607dce3b783292502) and its pinned submodules. See native/calls/build.sh for dependencies and patches. To regenerate app/libs/webrtc.jar use app/libs/prepare-calls.sh after resolving Gradle dependencies. See app/libs/WEBRTC-LICENSE.

For a device test, use two Telegram accounts on separate devices. Test both directions, including answering from a locked device, microphone mute, speaker routing, switching cameras and sharing a single app. Check the image on the second device. Stop projection from Android's system controls and verify that capture ends on both devices. Repeat with camera and microphone permission denied. Confirm that the ongoing call notification and microphone, camera and screen indicators disappear when either side hangs up.
