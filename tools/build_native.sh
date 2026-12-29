#!/usr/bin/env bash
# 重新编译 jniLibs 里的 libskykbd.so。
# 必须同时带上 skykbd.c（uinput/UHID/手柄）和 skykeys.c（音量键），
# 少一个就会出现「Kotlin 调 JNI 返回 false / UnsatisfiedLinkError」。
#
# Android 15+（API 35）要求 16 KB 页：.so 的 LOAD 段 p_align 必须是 16384，
# 否则新系统会弹「应用不兼容 16 KB」警告，未来版本直接拒绝安装。
# NDK r28 起 arm64 默认就是 16 KB，这里显式写死，旧 NDK 上也能出对齐的包。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/tools/android}/ndk/28.2.13676358}"
case "$NDK" in /*) ;;
  *) NDK="$(cd "$ROOT" && cd "$NDK" 2>/dev/null && pwd || echo "$NDK")" ;;
esac

HOST_TAG="linux-x86_64"
if [ -d "$NDK/toolchains/llvm/prebuilt/windows-x86_64" ]; then
  HOST_TAG="windows-x86_64"
fi
CC="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin/clang"
[ -x "$CC" ] || CC="$CC.exe"
SRC="$ROOT/app/src/main/jni"
OUT="$ROOT/app/src/main/jniLibs"

if [ ! -x "$CC" ]; then
  echo "找不到 NDK clang：$CC" >&2
  echo "请设置 ANDROID_NDK_HOME 指向 NDK 目录" >&2
  exit 1
fi

# 16 KB 对齐：max-page-size 决定 LOAD 的 p_align，common-page-size 决定段内布局
ALIGN=(-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384)

build() {
  local target="$1" abi="$2"
  echo "== $abi ($target)"
  mkdir -p "$OUT/$abi"
  "$CC" --target="$target" -shared -fPIC -O2 "${ALIGN[@]}" \
    -o "$OUT/$abi/libskykbd.so" \
    "$SRC/skykbd.c" "$SRC/skykeys.c" -llog
}

# abiFilters 只有 arm64-v8a / x86_64；armeabi-v7a 编了也不会进包
build aarch64-linux-android31 arm64-v8a
build x86_64-linux-android31 x86_64

echo "done:"
ls -l "$OUT"/*/libskykbd.so

# 自检：对齐不是 16384 就直接报错，别把会被系统拒装的包交出去
for so in "$OUT"/arm64-v8a/libskykbd.so "$OUT"/x86_64/libskykbd.so; do
  align="$(readelf -lW "$so" 2>/dev/null | awk '/^ *LOAD/{print $NF; exit}')"
  echo "$so LOAD align=$align"
  [ "$align" = "0x4000" ] || { echo "!! $so 不是 16 KB 对齐（期望 0x4000）" >&2; exit 1; }
done
