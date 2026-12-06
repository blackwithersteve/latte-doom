#!/usr/bin/env bash
# Ubuntu 22.04: latte_doom.so's dependencies as static PIC libraries into ~/latte-linux/prefix
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
top="${LATTE_LINUX:-$HOME/latte-linux}"
src="$top/src"
build="$top/build"
prefix="$top/prefix"
mkdir -p "$src" "$build" "$prefix"
export CC=gcc-12 CXX=g++-12
export PKG_CONFIG_PATH="$prefix/lib/pkgconfig"
jobs="$(nproc)"

fetch() {
    local name="$1" url="$2" want="${3:-}"
    if [ ! -f "$src/$name" ]; then
        curl -fL --retry 3 -o "$src/$name.part" "$url"
        mv "$src/$name.part" "$src/$name"
    fi
    local got
    got="$(sha256sum "$src/$name" | cut -d' ' -f1)"
    if [ -n "$want" ] && [ "$got" != "$want" ]; then
        echo "checksum mismatch for $name: $got" >&2
        exit 1
    fi
    [ -n "$want" ] || echo "sha256 $name $got"
}

unpack() {
    local name="$1" dir="$2"
    rm -rf "${build:?}/$dir"
    mkdir -p "$build/$dir"
    tar -xf "$src/$name" --strip-components=1 -C "$build/$dir"
}

cmake_pkg() {
    local dir="$1"
    shift
    [ ! -f "$prefix/.done-$dir" ] || return 0
    cmake -S "$build/$dir" -B "$build/$dir/_b" -G Ninja -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_INSTALL_PREFIX="$prefix" -DCMAKE_PREFIX_PATH="$prefix" -DCMAKE_INSTALL_LIBDIR=lib \
        -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DBUILD_SHARED_LIBS=OFF "$@"
    ninja -C "$build/$dir/_b" install
    touch "$prefix/.done-$dir"
}

auto_pkg() {
    local dir="$1"
    shift
    [ ! -f "$prefix/.done-$dir" ] || return 0
    (cd "$build/$dir" && CFLAGS="-O2 -fPIC" ./configure --prefix="$prefix" --libdir="$prefix/lib" \
        --enable-static --disable-shared --with-pic "$@" && make -j"$jobs" && make install)
    touch "$prefix/.done-$dir"
}

cmake_tar=cmake-4.5.1-linux-x86_64.tar.gz
fetch "$cmake_tar" https://github.com/Kitware/CMake/releases/download/v4.5.1/$cmake_tar \
    83b71181fb62b4fe8f26067a9321448572e7a43bd04ff6c7f54a24c33698f16d
if [ ! -x "$top/cmake/bin/cmake" ]; then
    mkdir -p "$top/cmake"
    tar -xf "$src/$cmake_tar" --strip-components=1 -C "$top/cmake"
fi
export PATH="$top/cmake/bin:$PATH"
export CMAKE_POLICY_VERSION_MINIMUM=3.5

while read -r name url sha; do
    [ -n "$name" ] || continue
    fetch "$name" "$url" "$sha"
    dir="${name%%-[0-9]*}"
    [ -f "$prefix/.done-$dir" ] || unpack "$name" "$dir"
done < "$here/sources.txt"
[ "${1:-}" != "fetch" ] || exit 0

cmake_pkg libogg -DINSTALL_DOCS=OFF -DBUILD_TESTING=OFF
cmake_pkg libvorbis -DBUILD_TESTING=OFF
cmake_pkg flac -DBUILD_PROGRAMS=OFF -DBUILD_EXAMPLES=OFF -DBUILD_TESTING=OFF -DBUILD_DOCS=OFF \
    -DINSTALL_MANPAGES=OFF -DBUILD_CXXLIBS=OFF -DWITH_OGG=ON
cmake_pkg opus -DOPUS_BUILD_PROGRAMS=OFF -DOPUS_BUILD_TESTING=OFF -DOPUS_INSTALL_PKG_CONFIG_MODULE=ON \
    -DOPUS_INSTALL_CMAKE_CONFIG_MODULE=ON
auto_pkg mpg123 --disable-components --enable-libmpg123
auto_pkg lame --disable-frontend --disable-decoder --disable-gtktest
cmake_pkg libsndfile -DBUILD_PROGRAMS=OFF -DBUILD_EXAMPLES=OFF -DBUILD_TESTING=OFF -DBUILD_REGTEST=OFF \
    -DENABLE_CPACK=OFF -DENABLE_PACKAGE_CONFIG=ON -DINSTALL_PKGCONFIG_MODULE=ON -DINSTALL_MANPAGES=OFF \
    -DENABLE_EXTERNAL_LIBS=ON -DENABLE_MPEG=ON
cmake_pkg openal-soft -DLIBTYPE=STATIC -DALSOFT_UTILS=OFF -DALSOFT_EXAMPLES=OFF -DALSOFT_TESTS=OFF \
    -DALSOFT_INSTALL_CONFIG=OFF -DALSOFT_INSTALL_HRTF_DATA=OFF -DALSOFT_INSTALL_AMBDEC_PRESETS=OFF \
    -DALSOFT_INSTALL_EXAMPLES=OFF -DALSOFT_INSTALL_UTILS=OFF -DALSOFT_BACKEND_SDL2=OFF -DALSOFT_BACKEND_SDL3=OFF \
    -DALSOFT_REQUIRE_ALSA=ON -DALSOFT_REQUIRE_PULSEAUDIO=ON -DALSOFT_REQUIRE_PIPEWIRE=ON
cmake_pkg SDL3 -DSDL_SHARED=OFF -DSDL_STATIC=ON -DSDL_TEST_LIBRARY=OFF -DSDL_TESTS=OFF -DSDL_EXAMPLES=OFF \
    -DSDL_INSTALL_DOCS=OFF -DSDL_X11=OFF -DSDL_WAYLAND=OFF -DSDL_KMSDRM=OFF -DSDL_VULKAN=OFF -DSDL_UNIX_CONSOLE_BUILD=ON
echo "deps ready in $prefix"
