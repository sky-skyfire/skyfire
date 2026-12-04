#!/usr/bin/env bash
# 重新编译 jniLibs 里的 libskykbd.so。
# 必须同时带上 skykbd.c（uinput/UHID/手柄）和 skykeys.c（音量键），
# 少一个就会出现「Kotlin 调 JNI 返回 false / UnsatisfiedLinkError」。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ROOT_WIN="$(cygpath -m "$ROOT")"
NDK="${ANDROID_NDK_HOME:?请先设置 ANDROID_NDK_HOME 指向 NDK 目录}"
case "$NDK" in /*) NDK="$(cygpath -m "$NDK")" ;; esac
CC="$NDK/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"
SRC="$ROOT_WIN/app/src/main/jni"
OUT="$ROOT_WIN/app/src/main/jniLibs"

if [ ! -x "$CC" ]; then
  echo "找不到 NDK clang：$CC" >&2
  echo "请设置 ANDROID_NDK_HOME 指向 NDK 目录" >&2
  exit 1
fi

build() {
  local target="$1" abi="$2"
  echo "== $abi ($target)"
  "$CC" --target="$target" -shared -fPIC -O2 \
    -o "$OUT/$abi/libskykbd.so" \
    "$SRC/skykbd.c" "$SRC/skykeys.c" -llog
}

build aarch64-linux-android31 arm64-v8a
build armv7a-linux-androideabi31 armeabi-v7a
build x86_64-linux-android31 x86_64

echo "done:"
ls -l "$OUT"/*/libskykbd.so
