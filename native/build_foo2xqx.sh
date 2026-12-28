#!/usr/bin/env bash
# Cross-compiles foo2xqx for Android and puts it where Gradle packages it:
#   app/src/main/jniLibs/<abi>/libfoo2xqx.so
# The file is a PIE *executable* with a library-style name: that is what lets the app exec it from its
# nativeLibraryDir on Android 10+ (see README, "Как это работает").
#
# Needs Android NDK 27.2.12479018, found via:
#   $ANDROID_NDK_HOME, $ANDROID_NDK_ROOT, $ANDROID_NDK,
#   $ANDROID_HOME/ndk/<version> (or $ANDROID_SDK_ROOT, ~/Android/Sdk), /opt/android-ndk.
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
OUT_ROOT="$HERE/../app/src/main/jniLibs"
API=24
NDK_VERSION=27.2.12479018

is_ndk() {
    [ -n "${1:-}" ] && [ -d "$1/toolchains/llvm/prebuilt" ] &&
        grep -q "^Pkg.Revision = ${NDK_VERSION}$" "$1/source.properties" 2>/dev/null
}

find_ndk() {
    local v sdk warned=""
    for v in "${ANDROID_NDK_HOME:-}" "${ANDROID_NDK_ROOT:-}" "${ANDROID_NDK:-}"; do
        if is_ndk "$v"; then echo "$v"; return 0; fi
        if [ -n "$v" ] && [[ " $warned " != *" $v "* ]]; then
            echo "Пропущена NDK $v: требуется $NDK_VERSION" >&2
            warned+=" $v"
        fi
    done
    for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk" "/opt/android-sdk"; do
        [ -n "$sdk" ] || continue
        if is_ndk "$sdk/ndk/$NDK_VERSION"; then echo "$sdk/ndk/$NDK_VERSION"; return 0; fi
    done
    if is_ndk "/opt/android-ndk"; then echo "/opt/android-ndk"; return 0; fi
    return 1
}

NDK=$(find_ndk) || {
    echo "Android NDK $NDK_VERSION не найден. Установите его:" >&2
    echo "  sdkmanager --install 'ndk;$NDK_VERSION' && export ANDROID_NDK_HOME=\$ANDROID_HOME/ndk/$NDK_VERSION" >&2
    exit 1
}
TOOLCHAIN=$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/ | head -n 1 | sed 's#/$##')
echo "NDK: $NDK"

build() {
    local abi=$1 triple=$2
    local cc="$TOOLCHAIN/bin/${triple}${API}-clang"
    local out="$OUT_ROOT/$abi"
    [ -x "$cc" ] || { echo "нет компилятора $cc" >&2; exit 1; }
    mkdir -p "$out"
    # -z max-page-size=16384: the binary must also load on devices with 16 KB memory pages (Android 15+)
    "$cc" -O2 -fPIE -pie -s -Wall -Wno-unused-result \
        -Wl,-z,max-page-size=16384 \
        -ffile-prefix-map="$HERE"=. \
        -I"$HERE/src" \
        -o "$out/libfoo2xqx.so" \
        "$HERE/src/foo2xqx.c" "$HERE/src/jbig.c" "$HERE/src/jbig_ar.c"
    echo "OK: $out/libfoo2xqx.so ($(wc -c < "$out/libfoo2xqx.so") bytes)"
}

build arm64-v8a   aarch64-linux-android
build armeabi-v7a armv7a-linux-androideabi
