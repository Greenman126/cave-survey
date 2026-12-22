#!/bin/sh
# Builds Survex's cavern for Cave Survey.
#
#   survex/build.sh OUT_DIR host                      cavern for this computer, as OUT_DIR/cavern
#   survex/build.sh OUT_DIR armeabi-v7a arm64-v8a ...  cavern for Android, as OUT_DIR/<abi>/libcavern.so
#
# Android builds need the NDK: set ANDROID_NDK_HOME (or ANDROID_NDK_ROOT / ANDROID_NDK_LATEST_HOME).
# The Android program is named libcavern.so so that Android installs it beside the app's
# libraries, the one place an app may run a program from. It is a program, not a library.
set -eu

here=$(cd "$(dirname "$0")" && pwd)
out=${1:?usage: build.sh OUT_DIR host|ABI...}
shift
[ $# -gt 0 ] || { echo "build.sh: name host or at least one Android ABI" >&2; exit 2; }
api=${CAVERN_ANDROID_API:-26}

srcs="cavern.c date.c commands.c datain.c hash.c listpos.c netskel.c network.c readval.c matrix.c
 img_for_survex.c netbits.c validate.c netartic.c thgeomag.c cmdline.c message.c str.c filename.c
 z_getopt.c getopt1.c"
files=""
for f in $srcs; do files="$files $here/src/$f"; done
files="$files $here/stub/proj_stub.c"
flags="-O2 -std=gnu11 -DHAVE_CONFIG_H -I$here -I$here/src -I$here/stub -w"

mkdir -p "$out"
for target in "$@"; do
  if [ "$target" = host ]; then
    ${CC:-cc} $flags $files -lm -o "$out/cavern"
    echo "built $out/cavern"
    continue
  fi
  ndk=${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-${ANDROID_NDK_LATEST_HOME:-}}}
  [ -n "$ndk" ] && [ -d "$ndk" ] || { echo "build.sh: set ANDROID_NDK_HOME to the Android NDK" >&2; exit 1; }
  host_tag=$(ls "$ndk/toolchains/llvm/prebuilt" | head -n 1)
  bin="$ndk/toolchains/llvm/prebuilt/$host_tag/bin"
  case "$target" in
    armeabi-v7a) triple=armv7a-linux-androideabi ;;
    arm64-v8a) triple=aarch64-linux-android ;;
    x86) triple=i686-linux-android ;;
    x86_64) triple=x86_64-linux-android ;;
    *) echo "build.sh: unknown ABI $target" >&2; exit 2 ;;
  esac
  mkdir -p "$out/$target"
  # Position-independent executable, as Android requires; 16 KB page alignment for new phones.
  "$bin/clang" --target="$triple$api" $flags -fPIE -pie -Wl,-z,max-page-size=16384 \
    $files -lm -o "$out/$target/libcavern.so"
  "$bin/llvm-strip" "$out/$target/libcavern.so"
  echo "built $out/$target/libcavern.so"
done
