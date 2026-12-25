#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds the program behind the Home Screen icons of Android apps (tools/androidapp) into
# build/guest-androidapp/AndroidApp, with the NDK's clang and lld: no Mac and no Apple SDK.
set -e
cd "$(dirname "$0")/.."
NDK="${ANDROID_NDK:-$ANDROID_HOME/ndk/29.0.14206865}"
BIN="$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)"
O=build/guest-androidapp
mkdir -p "$O/linker"
EXE=
[ ! -f "$BIN/ld.lld.exe" ] || EXE=.exe
# lld is the Mach-O linker when it is called ld64.lld.
cp -L "$BIN/ld.lld$EXE" "$O/linker/ld64.lld$EXE"
[ -z "$EXE" ] || cp "$BIN"/*.dll "$O/linker/"
"$BIN/clang$EXE" -target arm64-apple-ios16.0 -Os -Wall -Werror -ffreestanding -fno-stack-protector \
  -c tools/androidapp/main.c -o "$O/linker/main.o"
LD_LIBRARY_PATH="$BIN/../lib" "$O/linker/ld64.lld$EXE" -arch arm64 -platform_version ios 16.0 27.0 \
  -adhoc_codesign -o "$O/AndroidApp" "$O/linker/main.o" tools/androidapp/libSystem.tbd
ls -l "$O/AndroidApp"
