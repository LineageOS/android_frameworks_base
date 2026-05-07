# HidTestApp

A platform-signed test application designed to enumerate connected HID devices, query their metadata (Vendor ID, Product ID, Name, Report Descriptor, etc.), and interact with the `HidManager` and `HidDevice` APIs.

## Prerequisites

- A fully built AOSP environment.
- A connected target device or running Cuttlefish emulator.

## Build Instructions

1. Set up the AOSP build environment and select your target:
   ```bash
   source build/envsetup.sh
   lunch <target> # (e.g., lunch aosp_cf_x86_64_only_phone-trunk_staging-userdebug)
   ```

2. Compile the test application:
   ```bash
   m HidTestApp
   ```

## Deployment Instructions

1. Ensure your target device is connected and reachable:
   ```bash
   adb devices
   ```

2. Install the built APK to the device:
   ```bash
   adb install -r -g $OUT/testcases/HidTestApp/*/HidTestApp.apk
   ```
   *(The `-g` flag automatically grants all declared permissions at install time, though platform-signed apps will automatically receive the `ACCESS_HID` permission).*

## Enabling the Gated Feature Flag

The application's launcher entry activity is protected by an aconfig feature flag. You **must** enable the flag via the device shell before the activity is active and launchable:

```bash
adb shell device_config put input com.android.hardware.input.hid_api true
```

## Launching the Application

Start the main activity using `adb`:

```bash
adb shell am start -n com.android.hardware.hid.test.app/.HidApiActivity
```

Alternatively, you can open the **"HidTestApp"** icon directly from the launcher app drawer on your device.
