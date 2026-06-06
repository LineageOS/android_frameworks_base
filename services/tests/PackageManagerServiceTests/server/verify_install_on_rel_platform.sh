#!/bin/bash

# Example usage:
# m FrameworksServicesTests_install_uses_sdk_cinnamonbun
# ./verify_install_on_rel_platform.sh $OUT/testcases/FrameworksServicesTests_install_uses_sdk_cinnamonbun/x86_64/FrameworksServicesTests_install_uses_sdk_cinnamonbun.apk
#
# m FrameworksServicesTests_install_uses_sdk_zatanna
# ./verify_install_on_rel_platform.sh $OUT/testcases/FrameworksServicesTests_install_uses_sdk_zatanna/x86_64/FrameworksServicesTests_install_uses_sdk_zatanna.apk


APK_PATH=$1

if [ -z "$APK_PATH" ]; then
    echo "Usage: $0 <APK_PATH>"
    exit 1
fi

if [ ! -f "$APK_PATH" ]; then
    echo "File not found: $APK_PATH"
    exit 1
fi

# 1. Check device connected
device_connected=$(adb devices | grep -v "List of devices" | grep "device")
if [ -z "$device_connected" ]; then
    echo "No device connected via adb."
    exit 1
fi

# 2. Check release build
codename=$(adb shell getprop ro.build.version.codename)
if [ "$codename" != "REL" ]; then
    echo "Device is not running a release build (codename: $codename)."
    echo "Abort. Please connect a device of a release build."
    exit 1
fi

# 3. Check SDK version level >= 37.1
release_ver=$(adb shell getprop ro.build.version.sdk_full)
echo "Device release version: $release_ver"

# Parse major and minor version
IFS='.' read -r major minor <<< "$release_ver"

# Handle case where minor is empty (e.g., just "38")
if [ -z "$minor" ]; then
    minor=0
fi

if [ "$major" -gt 37 ]; then
    echo "SDK version is >= 37.1"
elif [ "$major" -eq 37 ] && [ "$minor" -ge 1 ]; then
    echo "SDK version is >= 37.1"
else
    echo "Warning: Device version is not at least 37.1 (found $release_ver). Proceeding anyway."
fi

# 4. Check APK codename using aapt
aapt_out=$(aapt dump badging "$APK_PATH")
if [ $? -ne 0 ]; then
    echo "Failed to run aapt on $APK_PATH"
    exit 1
fi

min_sdk=$(echo "$aapt_out" | grep "sdkVersion:" | sed -E "s/.*sdkVersion:'([^']*)'.*/\1/")
target_sdk=$(echo "$aapt_out" | grep "targetSdkVersion:" | sed -E "s/.*targetSdkVersion:'([^']*)'.*/\1/")

echo "APK minSdkVersion: $min_sdk"
echo "APK targetSdkVersion: $target_sdk"

# Check if either is a string (non-digit)
if [[ "$min_sdk" =~ ^[0-9]+$ ]] && [[ "$target_sdk" =~ ^[0-9]+$ ]]; then
    echo "Error: Neither minSdkVersion nor targetSdkVersion is a string codename."
    exit 1
fi

# 5. Install APK
echo "Attempting to install $APK_PATH..."
adb install "$APK_PATH"
if [ $? -eq 0 ]; then
    echo "Installation successful!"
else
    echo "Installation failed."
    exit 1
fi
