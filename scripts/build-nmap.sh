#!/usr/bin/env bash
# Cross compiles the official Nmap release for arm64 Android and places it inside the app.
set -euo pipefail
VERSION=7.95
ROOT="$PWD"
NDK="${ANDROID_NDK_LATEST_HOME:-$ANDROID_NDK_HOME}"
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
API=24
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
ASSETS="$ROOT/app/src/main/assets"

mkdir -p "$ROOT/build-nmap" "$JNI" "$ASSETS"
cd "$ROOT/build-nmap"
curl -fsSLO "https://nmap.org/dist/nmap-$VERSION.tar.bz2"
tar xjf "nmap-$VERSION.tar.bz2"
cd "nmap-$VERSION"

export CC="$TC/aarch64-linux-android$API-clang"
export CXX="$TC/aarch64-linux-android$API-clang++"
export AR="$TC/llvm-ar" RANLIB="$TC/llvm-ranlib" STRIP="$TC/llvm-strip"
export CFLAGS="-fPIE -O2" CXXFLAGS="-fPIE -O2"
export LDFLAGS="-pie -static-libstdc++"
export ac_cv_linux_vers=4

./configure --host=aarch64-linux-android --without-zenmap --without-ndiff --without-nping --without-ncat \
  --without-openssl --without-libssh2 --without-libz \
  --with-pcap=linux --with-libpcap=included --with-libpcre=included --with-libdnet=included --with-liblua=included
# the release tarball timestamps would otherwise try to regenerate the autotools files
make -j"$(nproc)" ACLOCAL=true AUTOMAKE=true AUTOCONF=true AUTOHEADER=true

"$STRIP" nmap
# Android only extracts and executes files named lib*.so from this folder
cp nmap "$JNI/libnmap.so"
rm -rf data && mkdir data
cp -r nmap-services nmap-service-probes nmap-protocols nmap-rpc nmap-mac-prefixes nmap-os-db \
  nse_main.lua scripts nselib data/
cp LICENSE "$ASSETS/nmap-license.txt"
(cd data && zip -qr "$ASSETS/nmap-data.zip" .)
file "$JNI/libnmap.so"
