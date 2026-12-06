#!/usr/bin/env bash
# After deps.sh: latte_doom.so and woof.pk3 into engine/out-linux
set -euo pipefail
cd "$(dirname "$0")/../.."
top="${LATTE_LINUX:-$HOME/latte-linux}"
prefix="$top/prefix"
export PATH="$top/cmake/bin:$PATH" CC=gcc-12 CXX=g++-12 PKG_CONFIG_PATH="$prefix/lib/pkgconfig"
build="engine/${1:-build-lib}"
out="engine/${2:-out-linux}"
args=(-G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_PREFIX_PATH="$prefix" -DWITH_FLUIDSYNTH=OFF -DWITH_XMP=OFF
    -DWITH_DISCORD_RPC=OFF -DCMAKE_PROJECT_Woof_INCLUDE="$PWD/engine/linux/woof-static.cmake" -DLATTE_LIB=ON
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DCMAKE_C_FLAGS="-ffp-contract=off -fvisibility=hidden ${LATTE_CFLAGS:-}"
    -DCMAKE_SHARED_LINKER_FLAGS="-static-libgcc -static-libstdc++ -Wl,--exclude-libs,ALL -Wl,-Bsymbolic -Wl,--no-undefined")
# Woof's bundled copies, as on Windows
for p in libebur128 pffft miniz spng yyjson; do args+=(-DCMAKE_DISABLE_FIND_PACKAGE_$p=ON); done
cmake -S engine/woof -B "$build" "${args[@]}"
ninja -C "$build" woof
mkdir -p "$out"
cp "$build/src/latte_doom.so" "$build/src/woof.pk3" "$out/"
