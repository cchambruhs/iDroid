#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Unpacks the parts only Xcode builds (guest/ and the Metal bundles) from an iDroid APK whose
# guest/, gpu/bundle and gpu/patches/reims-vgpu are this tree's, into build/, for a CI without a Mac.
# usage: scripts/apple-parts-from-apk.sh APK
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
unzip -q "$1" -d "$T"
A=$T/assets
put() { mkdir -p "build/$2"; cp -R "$A/$1" "build/$2/"; }
put gpu/reims-graphics.bundle gpu/bundle
put gpu-watch/reims-graphics.bundle gpu/bundle-watch
put gpu-mac/reims-graphics.bundle gpu/bundle-mac
put camera/ISP.mediacapture camera
put daemons/idroid-camera-zoom.dylib camera
put airplay/H264H7.videoencoder guest-airplay
put audio/iDroidAudio.driver guest-audio
put audio-mac/iDroidAudio.driver guest-audio-mac
put gamepad/GamepadOutput.plugin guest-gamepad
for f in idroid-installd idroid-pkgclient idroid-map-snapshot.dylib idroid-sensors.dylib idroid-status-bar.dylib; do put "daemons/$f" guest-installer; done
put daemons-mac/idroid-mac-input guest-installer
put share/Payload guest-installer/share
put daemons/idroid-dns guest-dns
cp "$A/daemons-mac/idroid-dns" build/guest-dns/idroid-dns-mac
put daemons/idroid-location guest-location
put cellular/idroid-cellular guest-cellular
for side in phone watch; do put "native-clock-$side/idroid-stopwatch.dylib" "guest-stopwatch/native-clock-$side"; done
# A zip made without the files' modes: the programs must be executable.
find build/guest-* build/gpu/bundle* build/camera -type f -exec chmod 755 {} +
