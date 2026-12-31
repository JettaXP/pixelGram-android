#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
abi=$1
export ANDROID_NDK_ROOT="${ANDROID_NDK_ROOT:-$ANDROID_HOME/ndk/28.2.13676358}"
export PATH="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
case "$abi" in
  arm64-v8a) triple=aarch64-linux-android; arch=arm64 ;;
  armeabi-v7a) triple=armv7a-linux-androideabi; arch=arm ;;
  x86_64) triple=x86_64-linux-android; arch=x86_64 ;;
  *) exit 2 ;;
esac
out="$PWD/calls-out/$abi"
mkdir -p "$out"
cd "$(mktemp -d)"
deps="$PWD/deps"
git init -q
git remote add origin https://github.com/TGX-Android/Telegram-X.git
git fetch -q --depth=1 origin 2258d6dbb5c2a163dd017a1607dce3b783292502
git checkout -q FETCH_HEAD
git submodule update --init --depth 1 --jobs 4 -- app/jni/tgvoip app/jni/third_party/{jni-utils,libvpx,libyuv,opus}
git clone -q --depth=1 --branch openssl-3.5.5 https://github.com/openssl/openssl.git
(
  cd openssl
  ./Configure "android-$arch" -D__ANDROID_API__=26 no-shared no-tests no-apps --libdir=lib --prefix="$deps"
  make -j3 install_dev
)
(
  cd app/jni/third_party/libvpx
  export CC="${triple}26-clang" CXX="${triple}26-clang++" AR=llvm-ar LD="${triple}26-clang++" STRIP=llvm-strip NM=llvm-nm RANLIB=llvm-ranlib
  ./configure --target=generic-gnu --enable-pic --enable-vp9-highbitdepth --disable-examples --disable-tools --disable-unit-tests --disable-docs --prefix="$deps"
  make -j3 install
)
cd app/jni
cp "$here/CMakeLists.txt" .
sed -i '/\/tgcalls\/group\//d; s/-Wall -Werror/-Wall/' tgvoip/BuildTgCalls.cmake
sed -i '/^  WEBRTC_USE_H264$/d; /^  avcodec$/d; /^  WEBRTC_OPUS_SUPPORT_DRED$/d' tgvoip/BuildWebRTC.cmake
sed -i '/-flto=full/d; /--exclude-libs/d' tgvoip/CMakeLists.txt
cp "$here/video.inc" tgvoip/
sed -i '/#include <tgcalls\/VideoCaptureInterface.h>/a #include <tgcalls/StaticThreads.h>
/struct TgCallsContext {/a\  std::shared_ptr<rtc::VideoSinkInterface<webrtc::VideoFrame>> receiver;\n  std::shared_ptr<tgcalls::VideoCaptureInterface> capture;
/^JNI_OBJECT_FUNC(jlong, voip_TgCallsController, preferredConnectionId/i #include "video.inc"' tgvoip/tgvoip.cpp
cmake -S . -B build -G Ninja -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static -DDEPS="$deps" \
  -DCMAKE_POLICY_VERSION_MINIMUM=3.10 -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_FLAGS_RELEASE="-O2 -DNDEBUG" -DCMAKE_C_FLAGS_RELEASE="-O2 -DNDEBUG"
cmake --build build --target tgcallsjni -j3
llvm-strip -o "$out/libtgcallsjni.so" build/tgvoip/libtgcallsjni.so
llvm-nm -D "$out/libtgcallsjni.so" > exports.txt
grep -F TgCallsController_setCapture exports.txt
grep -F VideoCameraCapturer_nativeGetJavaVideoCapturerObserver exports.txt
