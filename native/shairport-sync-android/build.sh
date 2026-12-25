#!/usr/bin/env bash
# Cross-compiles shairport-sync (classic AirPlay/RAOP, story #25) for
# aarch64-linux-android, along with its three dependencies that don't ship
# Android packages: popt, mbedtls and libconfig.
#
# Requires: the Android NDK (ANDROID_NDK_HOME, or sdkmanager's default
# location is used if unset), and Docker - used only to run autoreconf on
# the two dependencies whose release tarballs don't ship a pre-generated
# configure script (libconfig and shairport-sync itself); the actual
# cross-compilation runs directly on the host using the NDK's own
# toolchain, not inside the container.
#
# Output: $BUILD_DIR/shairport-sync (aarch64 Android ELF) plus the NDK's
# own libc++_shared.so, which must be pushed alongside it - the binary is
# dynamically linked against it and nothing on a stock Android system
# provides it system-wide.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD_DIR="${BUILD_DIR:-/tmp/shairport-sync-android-build}"
SYSROOT="$BUILD_DIR/sysroot"
ANDROID_API=26 # matches this project's minSdk
CONTAINER_NAME=shairport-sync-android-build

MBEDTLS_VERSION=4.3.0
MBEDTLS_SHA256=1c87cba094cb40f097ebe0eba440a74939b71dab4e1d0d566bc90749ff381d18
LIBCONFIG_VERSION=1.8.3
LIBCONFIG_SHA256=683f723d647befcdb36e1a4a61a83ae8c89dc7959ca872a7407b6c8152104162
SHAIRPORT_SYNC_VERSION=5.9
SHAIRPORT_SYNC_SHA256=4f64fa88742f980be8fb376938f8a5d5eab535bfb042da3184074d5ec7d0909e
# popt comes from `apt-get source` instead of a pinned tarball URL (see build_popt) - its
# integrity already rests on apt's own signature verification of the Debian archive, not a
# hash pinned here, and the exact source package version isn't known ahead of time.

: "${ANDROID_NDK_HOME:=/opt/homebrew/share/android-commandlinetools/ndk/29.0.14206865}"
if [ ! -d "$ANDROID_NDK_HOME" ]; then
  echo "ANDROID_NDK_HOME not found at $ANDROID_NDK_HOME - set it to your NDK install" >&2
  exit 1
fi

HOST_TAG=darwin-x86_64
case "$(uname -s)" in
  Linux) HOST_TAG=linux-x86_64 ;;
esac
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG"

export CC="$TOOLCHAIN/bin/aarch64-linux-android${ANDROID_API}-clang"
export CXX="$TOOLCHAIN/bin/aarch64-linux-android${ANDROID_API}-clang++"
export AR="$TOOLCHAIN/bin/llvm-ar"
export RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
export STRIP="$TOOLCHAIN/bin/llvm-strip"

mkdir -p "$BUILD_DIR" "$SYSROOT/include" "$SYSROOT/lib/pkgconfig"

log() { echo "=== $* ==="; }

# GitHub's archive/refs/tags/... tarballs aren't guaranteed byte-for-byte stable over time, and a
# plain curl has no integrity check at all - this catches a corrupted download or a tarball that
# changed out from under a pinned version, before it's extracted and built.
verify_checksum() {
  local file="$1" expected="$2"
  echo "$expected  $file" | shasum -a 256 -c - >/dev/null
}

start_container() {
  if ! docker ps -a --format '{{.Names}}' | grep -qx "$CONTAINER_NAME"; then
    log "Starting ephemeral Docker container for autoreconf (host tools are not touched)"
    docker run -d --name "$CONTAINER_NAME" -v "$BUILD_DIR:/work" debian:bookworm sleep infinity
    docker exec "$CONTAINER_NAME" bash -c \
      "apt-get update -qq && apt-get install -y -qq build-essential autoconf automake libtool pkg-config >/dev/null"
  elif [ -z "$(docker ps -q -f name="^${CONTAINER_NAME}\$")" ]; then
    docker start "$CONTAINER_NAME" >/dev/null
  fi
}

autoreconf_via_docker() {
  local src_dir_name="$1" # directory name under $BUILD_DIR
  start_container
  docker exec "$CONTAINER_NAME" bash -c "cd /work/$src_dir_name && autoreconf -fi"
}

# --- popt ---------------------------------------------------------------
build_popt() {
  [ -f "$SYSROOT/lib/libpopt.a" ] && { log "popt already built, skipping"; return; }
  log "Fetching popt (via Debian source package - already ships a generated configure)"
  start_container
  docker exec "$CONTAINER_NAME" bash -c \
    "cd /work && apt-get source popt >/dev/null 2>&1 || (echo 'deb-src http://deb.debian.org/debian bookworm main' >> /etc/apt/sources.list && apt-get update -qq && apt-get source popt >/dev/null)"
  local popt_dir
  popt_dir=$(docker exec "$CONTAINER_NAME" bash -c "ls -d /work/popt-*/ | head -1" | tr -d '\r')
  popt_dir=$(basename "$popt_dir")

  log "Cross-compiling popt"
  (
    cd "$BUILD_DIR/$popt_dir"
    # Bionic only declares glob()/globfree() from API 28 onward (this
    # project targets 26); forcing popt's own non-glob fallback avoids
    # needing a newer minSdk just for this.
    ./configure --host=aarch64-linux-android --disable-shared --enable-static \
      --prefix="$SYSROOT" ac_cv_header_glob_h=no
    make -j8
    make install
  )
}

# --- mbedtls --------------------------------------------------------------
build_mbedtls() {
  [ -f "$SYSROOT/lib/libmbedtls.a" ] && { log "mbedtls already built, skipping"; return; }
  log "Fetching mbedtls $MBEDTLS_VERSION"
  curl -fsSL -o "$BUILD_DIR/mbedtls.tar.bz2" \
    "https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-${MBEDTLS_VERSION}/mbedtls-${MBEDTLS_VERSION}.tar.bz2"
  verify_checksum "$BUILD_DIR/mbedtls.tar.bz2" "$MBEDTLS_SHA256"
  tar -xjf "$BUILD_DIR/mbedtls.tar.bz2" -C "$BUILD_DIR"

  log "Cross-compiling mbedtls"
  (
    cd "$BUILD_DIR/mbedtls-${MBEDTLS_VERSION}"
    cmake -B build-android \
      -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
      -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM="android-${ANDROID_API}" \
      -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$SYSROOT" \
      -DENABLE_TESTING=OFF -DENABLE_PROGRAMS=OFF
    cmake --build build-android -j8
    cmake --install build-android
  )
}

# --- libconfig ------------------------------------------------------------
build_libconfig() {
  [ -f "$SYSROOT/lib/libconfig.a" ] && { log "libconfig already built, skipping"; return; }
  log "Fetching libconfig $LIBCONFIG_VERSION"
  curl -fsSL -o "$BUILD_DIR/libconfig.tar.gz" \
    "https://github.com/hyperrealm/libconfig/archive/refs/tags/v${LIBCONFIG_VERSION}.tar.gz"
  verify_checksum "$BUILD_DIR/libconfig.tar.gz" "$LIBCONFIG_SHA256"
  rm -rf "$BUILD_DIR/libconfig-${LIBCONFIG_VERSION}"
  tar -xzf "$BUILD_DIR/libconfig.tar.gz" -C "$BUILD_DIR"

  autoreconf_via_docker "libconfig-${LIBCONFIG_VERSION}"

  log "Cross-compiling libconfig"
  (
    cd "$BUILD_DIR/libconfig-${LIBCONFIG_VERSION}"
    CFLAGS="-I$SYSROOT/include" LDFLAGS="-L$SYSROOT/lib" \
      ./configure --host=aarch64-linux-android --disable-shared --enable-static \
      --disable-examples --prefix="$SYSROOT"
    # The doc/ subdir needs makeinfo, which isn't installed and isn't
    # needed for this story - only the library itself is.
    (cd lib && make -j8 && make install)
  )
}

# --- shairport-sync --------------------------------------------------------
build_shairport_sync() {
  log "Fetching shairport-sync $SHAIRPORT_SYNC_VERSION"
  curl -fsSL -o "$BUILD_DIR/shairport-sync.tar.gz" \
    "https://github.com/mikebrady/shairport-sync/archive/refs/tags/${SHAIRPORT_SYNC_VERSION}.tar.gz"
  verify_checksum "$BUILD_DIR/shairport-sync.tar.gz" "$SHAIRPORT_SYNC_SHA256"
  rm -rf "$BUILD_DIR/shairport-sync-${SHAIRPORT_SYNC_VERSION}"
  tar -xzf "$BUILD_DIR/shairport-sync.tar.gz" -C "$BUILD_DIR"

  local src="$BUILD_DIR/shairport-sync-${SHAIRPORT_SYNC_VERSION}"
  patch -p1 -d "$src" < "$SCRIPT_DIR/patches/0001-android-cross-compile-support.patch"
  patch -p1 -d "$src" < "$SCRIPT_DIR/patches/0002-add-aaudio-backend.patch"
  cp "$SCRIPT_DIR/android_pthread_compat.c" "$SCRIPT_DIR/android_pthread_compat.h" \
    "$SCRIPT_DIR/audio_aaudio.c" "$SCRIPT_DIR/test_aaudio_backend.c" "$src/"

  autoreconf_via_docker "shairport-sync-${SHAIRPORT_SYNC_VERSION}"

  log "Cross-compiling shairport-sync"
  (
    cd "$src"
    CFLAGS="-I$SYSROOT/include" LDFLAGS="-L$SYSROOT/lib" \
      PKG_CONFIG_LIBDIR="$SYSROOT/lib/pkgconfig" \
      LIBS="-ltfpsacrypto -lmbedcrypto -lmbedx509" \
      ./configure --host=aarch64-linux-android --with-ssl=mbedtls --with-aaudio --with-dummy \
      --with-tinysvcmdns --with-hammerton --without-ffmpeg --without-pkg-config
    make -j8
  )
  cp "$src/shairport-sync" "$BUILD_DIR/shairport-sync"
  cp "$TOOLCHAIN/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" "$BUILD_DIR/"
}

build_popt
build_mbedtls
build_libconfig
build_shairport_sync

log "Done: $BUILD_DIR/shairport-sync"
file "$BUILD_DIR/shairport-sync"
echo "Push alongside $BUILD_DIR/libc++_shared.so and run with LD_LIBRARY_PATH set to its directory."
