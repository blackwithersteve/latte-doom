#!/usr/bin/env bash
# Builds the latte_doom library into engine/out with woof.pk3 and its MinGW runtime DLLs. Run in an MSYS2 MINGW64 shell.
set -euo pipefail
cd "$(dirname "$0")/.."
cmake -S engine/woof -B engine/build-lib -G Ninja -DCMAKE_BUILD_TYPE=Release \
    -DWITH_FLUIDSYNTH=OFF -DWITH_XMP=OFF -DWITH_DISCORD_RPC=OFF -DLATTE_LIB=ON
ninja -C engine/build-lib woof
mkdir -p engine/out
cp engine/build-lib/src/latte_doom.dll engine/build-lib/src/woof.pk3 engine/out/
for dep in $(ldd engine/build-lib/src/latte_doom.dll | awk '/mingw64/ {print $3}'); do
    cp "$dep" engine/out/
done
