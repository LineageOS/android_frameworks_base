# HAGC Playback Demo App (HagcDemo)

This directory contains the AOSP port of the HAGC (Headroom-Adaptive Gain Curves) playback demo app.
The app is written in Jetpack Compose and uses Jetpack Media3 (ExoPlayer) for video decoding and playback.

## Directory Structure

*   `src/`: Kotlin source code.
    *   `common/`: Utility classes for parsing HAGC metadata and generating LUTs dynamically.
    *   `playback/`: The main application UI (`MainActivity`) and player wrapper (`SimpleMediaPlayer`).
*   `assets/`: Video assets.
    *   `externalmetadata/`: Hardcoded video assets and their corresponding HAGC metadata in JSON format.
    *   `embedded/`: Video assets with embedded HAGC metadata in the video file container.
*   `Android.bp`: Soong build configuration.
*   `AndroidManifest.xml`: App manifest.

## Building and Installing

The app is configured as an `android_test` in Soong, meaning it is signed with the platform key and has access to hidden platform APIs.

To build and install the app, ensure you have set up your AOSP build environment, then run:

```bash
# Build the app
m HagcDemo

# Install the APK
adb install -r ${ANDROID_PRODUCT_OUT}/data/app/HagcDemo/HagcDemo.apk
```

## Device Configuration

No special device configuration is required for basic playback, as the necessary platform APIs are accessible to the app by default (via `platform_apis: true` in `Android.bp`), and the `android.media.codec.agtm_metadata` flag is enabled by default in AOSP.

### Optional Debug Configurations

The following configurations can be used to force specific behaviors for testing. **Note: These commands require root access (`adb root`).**

*   **Force HAGC fallback to Skia shaders on GPU in SurfaceFlinger (bypassing hardware LUTs):**
    ```bash
    adb root
    adb shell setprop debug.sf.force_agtm_without_luts true
    adb shell stop && adb shell start
    # To revert:
    # adb root
    # adb shell setprop debug.sf.force_agtm_without_luts false
    # adb shell stop && adb shell start
    ```

*   **Force GPU composition in the system compositor:**
    This option forces GPU composition and can be used for debugging (e.g., to always apply the LUTs provided by DisplayLuts using GPU regardless of hardware support).
    ```bash
    adb root
    adb shell sfdo force-client-composition enabled
    # To revert:
    # adb root
    # adb shell sfdo force-client-composition disabled
    ```
