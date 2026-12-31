#!/system/bin/sh
# Standalone ZSound bridge: test the contract, not device or firmware names.
SKIPMOUNT=true

[ "${ARCH:-}" = "arm64" ] || abort "ARM64 required (arm64-v8a payload only)"

# Native ART backend has been validated only on Android 16 (SDK 36).
sdk="$(getprop ro.build.version.sdk 2>/dev/null)" || abort "Cannot determine Android SDK"
[ "$sdk" = "36" ] || abort "Android 16 (SDK 36) required; ART backend not verified for this SDK"

require_system_package() {
    pkg="$1"
    result="$(cmd package list packages -s -U --user 0 "$pkg" 2>/dev/null)" ||
        abort "Cannot inspect system package: $pkg"
    printf '%s\n' "$result" | grep -Fx "package:$pkg uid:1000" >/dev/null ||
        abort "Compatible system package (UID 1000) required: $pkg"
}

require_system_package "com.android.ztescreenshot"
require_system_package "com.zte.zsound"

# No comparison of APK versionName/versionCode, model, or firmware build ID.
# This check proves presence, not the complete schema; the runtime checks
# reflective methods and handles provider-query failures separately.
dumpsys package com.zte.zsound 2>/dev/null |
    grep -F "[com.zte.zsound.provider.AppVolumeProvider]:" >/dev/null ||
    abort "Compatible ZSound AppVolumeProvider not found"

ui_print "ZSound compatibility precheck passed"
ui_print "Android 16 / ARM64 / stock recorder and ZSound present"
ui_print "Runtime compatibility still depends on supported OEM interfaces"
