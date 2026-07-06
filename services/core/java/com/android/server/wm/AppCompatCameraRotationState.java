/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.wm;

import static android.app.WindowConfiguration.ROTATION_UNDEFINED;
import static android.view.Surface.ROTATION_0;
import static android.view.Surface.ROTATION_180;

import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_CAMERA_COMPAT;
import static com.android.server.wm.AppCompatCameraPolicy.TAG_CAMERA_COMPAT;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.view.Display;
import android.view.Surface;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.protolog.ProtoLog;
import com.android.window.flags.Flags;

/**
 * Provider for the camera rotation and sensor orientation info used to setup camera compat mode.
 *
 * <p>{@link AppCompatCameraRotationState} monitors whether the app currently using the camera is
 * on a built-in display (rotates with the built-in camera) or an external display, and returns the
 * display rotation apps should use to keep the preview upright:
 * <ul>
 *     <li>If running on a built-in display, relevant rotation is {@link Display#getRotation()}.
 *     <li>If running on an external display, only the sensor rotation matters, received from
 *     {@link OrientationEventListener}.
 * </ul>
 */
class AppCompatCameraRotationState {
    @Nullable
    @VisibleForTesting
    WindowOrientationListener mOrientationEventListener;

    @NonNull
    private final WindowManagerService mWmService;
    @NonNull
    private final CameraStateMonitor mCameraStateMonitor;

    private int mDisplayRotationIfExternal = ROTATION_UNDEFINED;

    AppCompatCameraRotationState(@NonNull WindowManagerService wmService,
            @NonNull CameraStateMonitor cameraStateMonitor) {
        mWmService = wmService;
        mCameraStateMonitor = cameraStateMonitor;
    }

    void dispose() {
        disableSensorListener();
    }

    void enableSensorListener() {
        if (!Flags.cameraCompatConnectedDisplayTreatmentReenable()) {
            return;
        }
        if (mOrientationEventListener != null) {
            return;
        }
        mOrientationEventListener = new WindowOrientationListener(mWmService.mContext,
                mWmService.mH, Surface.ROTATION_0) {
            @Override
            public void onProposedRotationChanged(@Surface.Rotation int rotation) {
                synchronized (mWmService.mGlobalLock) {
                    if (rotation != mDisplayRotationIfExternal) {
                        mDisplayRotationIfExternal = rotation;
                        AppCompatCameraPolicy.onCameraRotatedForExternalDisplay(mWmService,
                                mDisplayRotationIfExternal);
                    }
                }
            }

            @Override
            boolean isRotationResolverEnabled() {
                return false; // Disable face detection
            }

            @Override
            public boolean isKeyguardShowingAndNotOccluded() {
                return mWmService.isKeyguardShowingAndNotOccluded();
            }
        };
        mOrientationEventListener.enable();
    }

    void disableSensorListener() {
        if (mOrientationEventListener != null) {
            mOrientationEventListener.disable();
            mOrientationEventListener = null;
            mDisplayRotationIfExternal = ROTATION_UNDEFINED;
        }
    }

    /**
     * Whether the natural orientation (not the current rotation) of the camera is portrait.
     *
     * <p>This orientation is equal to the natural orientation of the display it is tied to
     * (built-in display).
     */
    boolean isCameraDeviceNaturalOrientationPortrait(@NonNull ActivityRecord activity) {
        final String cameraId = mCameraStateMonitor.getCameraId(activity);
        if (cameraId == null) {
            ProtoLog.e(WM_DEBUG_CAMERA_COMPAT, "%s: CameraId unknown: %s. Defaulting to portrait"
                            + " camera.", TAG_CAMERA_COMPAT, cameraId);
            return true;
        }
        final CameraStateMonitor.AvailableCameraCharacteristics characteristics =
                mCameraStateMonitor.getAvailableCameraCharacteristics(cameraId);
        if (characteristics == null) {
            ProtoLog.e(WM_DEBUG_CAMERA_COMPAT, "%s: Cannot get camera characteristics for "
                    + "cameraId: %s. Defaulting to portrait camera.", TAG_CAMERA_COMPAT, cameraId);
            return true;
        }
        // Portrait sensors have orientation 90 or 270, and landscape sensors have 0 or 180.
        return characteristics.mSensorOrientation % 180 != 0;
    }

    /**
     * Returns relevant rotation of the relevant "device", whether it is a camera or display.
     *
     *<p>This is the offset that apps should use to rotate the camera preview. Difference in this
     * value and what the app expects given their requested orientation informs camera compat setup.
     */
    int getCameraDeviceRotation(@NonNull DisplayContent displayContent) {
        if (!Flags.cameraCompatConnectedDisplayTreatmentReenable()
                || !isExternalDisplay(displayContent)) {
            return displayContent.getRotation();
        }
        return mDisplayRotationIfExternal;
    }

    // TODO(b/425599049): support external cameras.
    /**
     * Whether the device relevant for camera is in portrait orientation.
     *
     * <p>This is either the display rotation when running on an internal display, or the camera
     * rotation when running on an external display.
     */
    boolean isCameraDeviceOrientationPortrait(@NonNull DisplayContent displayContent,
            @NonNull ActivityRecord activity) {
        final int cameraDisplayRotation = getCameraDeviceRotation(displayContent);
        final boolean isDisplayInItsNaturalOrientation = (cameraDisplayRotation == ROTATION_0
                || cameraDisplayRotation == ROTATION_180);
        // Display is in portrait if and only if: portrait device is in its natural orientation,
        // or landscape device is not in its natural orientation.
        // `isPortraitCamera <=> isDisplayInItsNaturalOrientation` is equivalent to
        // `isPortraitCamera XOR !isDisplayInItsNaturalOrientation`.
        return isCameraDeviceNaturalOrientationPortrait(activity)
                ^ !isDisplayInItsNaturalOrientation;
    }

    boolean isExternalDisplay(@NonNull DisplayContent displayContent) {
        return displayContent.getDisplay().getType() == Display.TYPE_EXTERNAL;
    }
}
