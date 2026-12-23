#!/usr/bin/env bash
# Baut die FFmpeg-Tondecoder für den Player (Dolby, DTS, TrueHD und die übrigen Tonformate).
#
# FFmpeg wird ohne --enable-gpl und ohne --enable-nonfree gebaut und bleibt damit unter der LGPL 2.1.
# Das Ergebnis landet in src/main/jniLibs und wird nicht eingecheckt.
#
# Aufruf: ANDROID_HOME=/pfad/zum/sdk decoder-ffmpeg/baue-ffmpeg.sh
set -euo pipefail

FFMPEG_VERSION=6.0.1
FFMPEG_SHA256=9b16b8731d78e596b4be0d720428ca42df642bb2d78342881ff7f5bc29fc9623
NDK_VERSION=27.2.12479018
CMAKE_VERSION=3.22.1
# Android-Schnittstelle, für die gebaut wird. Darf nicht über minSdk liegen.
API=25
DECODERS=(ac3 eac3 dca mlp truehd aac alac flac mp3 opus vorbis)
ABIS=(${FRAMES_ABIS:-armeabi-v7a arm64-v8a x86_64})

HIER="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:?ANDROID_HOME zeigt auf das Android-SDK}"
NDK="$SDK/ndk/$NDK_VERSION"
ARBEIT="${FRAMES_FFMPEG_ARBEIT:-$HIER/build/ffmpeg}"
case "$(uname -s)" in Darwin) HOST=darwin-x86_64 ;; *) HOST=linux-x86_64 ;; esac
TOOLS="$NDK/toolchains/llvm/prebuilt/$HOST/bin"
KERNE="$(nproc 2>/dev/null || sysctl -n hw.ncpu)"

[ -d "$TOOLS" ] || { echo "NDK $NDK_VERSION fehlt: sdkmanager \"ndk;$NDK_VERSION\" \"cmake;$CMAKE_VERSION\""; exit 1; }

mkdir -p "$ARBEIT"
ARCHIV="$ARBEIT/ffmpeg-$FFMPEG_VERSION.tar.xz"
[ -f "$ARCHIV" ] || curl -fsSL "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz" -o "$ARCHIV"
if command -v sha256sum >/dev/null; then echo "$FFMPEG_SHA256  $ARCHIV" | sha256sum -c -
else echo "$FFMPEG_SHA256  $ARCHIV" | shasum -a 256 -c -; fi

baue() {
  local abi="$1" quelle="$ARBEIT/$1" ziel=("--disable-asm")
  case "$abi" in
    armeabi-v7a) ziel=(--arch=arm --cpu=armv7-a "--cross-prefix=$TOOLS/armv7a-linux-androideabi$API-"
                       "--extra-cflags=-march=armv7-a -mfloat-abi=softfp" "--extra-ldflags=-Wl,--fix-cortex-a8") ;;
    arm64-v8a)   ziel=(--arch=aarch64 --cpu=armv8-a "--cross-prefix=$TOOLS/aarch64-linux-android$API-") ;;
    # Nur für 32-Bit-Emulatoren: FRAMES_ABIS=x86
    x86)         ziel=(--arch=x86 --cpu=i686 --disable-asm "--cross-prefix=$TOOLS/i686-linux-android$API-") ;;
    x86_64)      ziel=(--arch=x86_64 --cpu=x86-64 --disable-asm "--cross-prefix=$TOOLS/x86_64-linux-android$API-") ;;
  esac
  rm -rf "$quelle" && mkdir -p "$quelle"
  tar -xJf "$ARCHIV" -C "$quelle" --strip-components=1
  cp "$HIER"/src/main/jni/{ffmpeg_jni.cc,CMakeLists.txt} "$quelle/"
  (
    cd "$quelle"
    ./configure "--libdir=android-libs/$abi" "${ziel[@]}" \
      "--nm=$TOOLS/llvm-nm" "--ar=$TOOLS/llvm-ar" "--ranlib=$TOOLS/llvm-ranlib" "--strip=$TOOLS/llvm-strip" \
      --target-os=android --enable-static --disable-shared --disable-doc --disable-programs --disable-everything \
      --disable-avdevice --disable-avformat --disable-swscale --disable-postproc --disable-avfilter --disable-symver \
      --enable-swresample --extra-ldexeflags=-pie --disable-v4l2-m2m --disable-vulkan \
      "${DECODERS[@]/#/--enable-decoder=}"
    grep -q 'define CONFIG_GPL 0' config.h && grep -q 'define CONFIG_NONFREE 0' config.h
    make -j"$KERNE"
    make install-libs
    # Die CMake-Datei von Media3 erwartet FFmpeg im Unterordner „ffmpeg“.
    ln -sfn . ffmpeg
    "$SDK/cmake/$CMAKE_VERSION/bin/cmake" -S . -B jni-build -G Ninja \
      "-DCMAKE_MAKE_PROGRAM=$SDK/cmake/$CMAKE_VERSION/bin/ninja" \
      "-DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake" \
      "-DANDROID_ABI=$abi" "-DANDROID_PLATFORM=android-$API" -DCMAKE_BUILD_TYPE=Release \
      "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384"
    "$SDK/cmake/$CMAKE_VERSION/bin/cmake" --build jni-build
  ) >"$ARBEIT/$abi.log" 2>&1 || { tail -40 "$ARBEIT/$abi.log"; echo "Bau für $abi fehlgeschlagen"; return 1; }
  mkdir -p "$HIER/src/main/jniLibs/$abi"
  "$TOOLS/llvm-strip" --strip-unneeded "$quelle/jni-build/libffmpegJNI.so" -o "$HIER/src/main/jniLibs/$abi/libffmpegJNI.so"
  echo "$abi fertig: $(du -h "$HIER/src/main/jniLibs/$abi/libffmpegJNI.so" | cut -f1)"
}

for abi in "${ABIS[@]}"; do baue "$abi"; done
