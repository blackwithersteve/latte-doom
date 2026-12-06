#!/usr/bin/env bash
# Ubuntu 22.04, as root: what deps.sh needs
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get install -y -q build-essential g++-12 gcc-12 cmake ninja-build pkg-config git python3 python3-pil autoconf \
    automake libtool curl ca-certificates xz-utils unzip rsync libasound2-dev libpulse-dev libpipewire-0.3-dev
