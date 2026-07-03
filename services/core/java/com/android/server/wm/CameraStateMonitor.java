/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_CAMERA_COMPAT;
import static com.android.server.wm.AppCompatCameraPolicy.TAG_CAMERA_COMPAT;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WITH_CLASS_NAME;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WM;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.protolog.ProtoLog;

import java.io.PrintWriter;

/**
 * Class that listens to camera open/closed signals, keeps track of the current apps using camera,
 * and notifies listeners.
 */
class CameraStateMonitor {
    private static final String TAG = TAG_WITH_CLASS_NAME ? "CameraStateMonitor" : TAG_WM;
    // Delay for updating letterbox after Camera connection is closed. Needed to avoid flickering
    // when an app is flipping between front and rear cameras or when size compat mode is restarted.
    // TODO(b/330148095): Investigate flickering without using delays, remove them if possible.
    private static final int CAMERA_CLOSED_LETTERBOX_UPDATE_DELAY_MS = 2000;
    // Delay for updating letterboxing after Camera connection is opened. This delay is selected to
    // be long enough to avoid conflicts with transitions on the app's side.
    // Using a delay < CAMERA_CLOSED_ROTATION_UPDATE_DELAY_MS to avoid flickering when an app
    // is flipping between front and rear cameras (in case requested orientation changes at
    // runtime at the same time) or when size compat mode is restarted.
    // TODO(b/330148095): Investigate flickering without using delays, remove them if possible.
    private static final int CAMERA_OPENED_LETTERBOX_UPDATE_DELAY_MS =
            CAMERA_CLOSED_LETTERBOX_UPDATE_DELAY_MS / 2;

    /** Returns the information about apps using camera, for logging purposes. */
    @NonNull
    private final WindowManagerService mWmService;
    @Nullable
    private final CameraManager mCameraManager;
    @NonNull
    private final Handler mHandler;

    @VisibleForTesting
    final AppCompatCameraStateStrategyForTask mAppCompatCameraStateStrategy;
    @VisibleForTesting
    final AppCompatCameraStatePolicy mAppCompatCameraStatePolicy;

    /** Available camera characteristics per cameraId. */
    private final ArrayMap<String, AvailableCameraCharacteristics> mAvailableCameraCharacteristics =
            new ArrayMap<>();

    /**
     * Value toggled on {@link #startListeningToCameraState()} to {@code true} and on {@link
     * #stopListeningToCameraState()} to {@code false}.
     */
    private boolean mIsListeningToCameraState;

    private final CameraManager.AvailabilityCallback mAvailabilityCallback =
            new  CameraManager.AvailabilityCallback() {
                @Override
                public void onCameraOpened(@NonNull String cameraId, @NonNull String packageId) {
                    synchronized (mWmService.mGlobalLock) {
                        notifyCameraOpenedWithDelay(cameraId, packageId);
                    }
                }
                @Override
                public void onCameraClosed(@NonNull String cameraId) {
                    synchronized (mWmService.mGlobalLock) {
                        notifyCameraClosedWithDelay(cameraId);
                    }
                }

                @Override
                public void onCameraAvailable(@NonNull String cameraId) {
                    super.onCameraAvailable(cameraId);
                    synchronized (mWmService.mGlobalLock) {
                        fetchCameraCharacteristics(cameraId);
                    }
                }

                @Override
                public void onCameraRemoved(@NonNull String cameraId) {
                    super.onCameraRemoved(cameraId);
                    synchronized (mWmService.mGlobalLock) {
                        mAvailableCameraCharacteristics.remove(cameraId);
                    }
                }
            };

    CameraStateMonitor(@NonNull WindowManagerService wmService, @NonNull Handler handler,
            @NonNull AppCompatCameraStatePolicy appCompatCameraStatePolicy) {
        // This constructor is called from WindowManagerService constructor.
        mHandler = handler;
        mAppCompatCameraStatePolicy = appCompatCameraStatePolicy;
        mWmService = wmService;
        mCameraManager = mWmService.mContext.getSystemService(CameraManager.class);
        mAppCompatCameraStateStrategy = new AppCompatCameraStateStrategyForTask(mWmService);
    }

    /** Starts listening to camera opened/closed signals. */
    void startListeningToCameraState() {
        if (mCameraManager != null) {
            mCameraManager.registerAvailabilityCallback(
                    new HandlerExecutor(mHandler), mAvailabilityCallback);
        }
        mIsListeningToCameraState = true;
    }

    /** Stops listening to camera opened/closed signals. */
    void stopListeningToCameraState() {
        if (mCameraManager != null) {
            mCameraManager.unregisterAvailabilityCallback(mAvailabilityCallback);
        }
        mIsListeningToCameraState = false;
    }

    /**
     * Returns whether {@link CameraStateMonitor} is listening to camera opened/closed
     * signals.
     */
    @VisibleForTesting
    boolean isListeningToCameraState() {
        return mIsListeningToCameraState;
    }

    void dump(@NonNull PrintWriter pw, @NonNull String prefix) {
        pw.println(prefix + "CameraStateMonitor:");
        pw.println(prefix + "  activeCameraConnections=" + mAppCompatCameraStateStrategy);
        pw.println(prefix + "  mAvailableRotateAndCropModesForCamera="
                + mAvailableCameraCharacteristics);
    }

    private void notifyCameraOpenedWithDelay(@NonNull String cameraId,
            @NonNull String packageName) {
        // Some apps can’t handle configuration changes coming at the same time with Camera setup so
        // delaying orientation update to accommodate for that.
        // If an activity is restarting or camera is flipping, the camera connection can be
        // quickly closed and reopened.
        ProtoLog.v(WM_DEBUG_CAMERA_COMPAT, "%s: Camera %s is open for package %s",
                TAG_CAMERA_COMPAT, cameraId, packageName);
        final CameraAppInfo cameraAppInfo = mAppCompatCameraStateStrategy.trackOnCameraOpened(
                cameraId, packageName);
        mHandler.postDelayed(() -> {
            synchronized (mWmService.mGlobalLock) {
                notifyCameraOpenedInternal(cameraAppInfo);
            }}, CAMERA_OPENED_LETTERBOX_UPDATE_DELAY_MS);
    }

    private void notifyCameraOpenedInternal(@NonNull CameraAppInfo cameraAppInfo) {
        mAppCompatCameraStateStrategy.notifyPolicyCameraOpenedIfNeeded(cameraAppInfo,
                mAppCompatCameraStatePolicy);
    }

    /**
     * Processes camera closed, and schedules notifying listeners.
     *
     * <p>The delay is introduced to avoid flickering when switching between front and back camera,
     * and when an activity is refreshed due to camera compat treatment.
     */
    private void notifyCameraClosedWithDelay(@NonNull String cameraId) {
        ProtoLog.v(WM_DEBUG_CAMERA_COMPAT, "%s: Camera %s is closed.", TAG_CAMERA_COMPAT,
                cameraId);
        scheduleRemoveCameraId(cameraId);
    }

    /** Returns whether a given activity holds any camera opened. */
    boolean isCameraRunningForActivity(@NonNull ActivityRecord activity) {
        return mAppCompatCameraStateStrategy.isCameraRunningForActivity(activity);
    }

    /** Returns whether a given activity holds a specific camera opened. */
    // TODO(b/336474959): try to decouple `cameraId` from the listeners.
    boolean isCameraWithIdRunningForActivity(@NonNull ActivityRecord activity,
            @NonNull String cameraId) {
        return mAppCompatCameraStateStrategy.isCameraWithIdRunningForActivity(activity, cameraId);
    }

    // Delay is needed to avoid rotation flickering when an app is flipping between front and
    // rear cameras, when size compat mode is restarted or activity is being refreshed.
    private void scheduleRemoveCameraId(@NonNull String cameraId) {
        final CameraAppInfo cameraAppInfo =
                mAppCompatCameraStateStrategy.trackOnCameraClosed(cameraId);
        mHandler.postDelayed(() ->  {
            synchronized (mWmService.mGlobalLock) {
                removeCameraId(cameraAppInfo);
            }}, CAMERA_CLOSED_LETTERBOX_UPDATE_DELAY_MS);
    }

    private void removeCameraId(@NonNull CameraAppInfo cameraAppInfo) {
        final boolean completed = mAppCompatCameraStateStrategy.notifyPolicyCameraClosedIfNeeded(
                cameraAppInfo, mAppCompatCameraStatePolicy);
        if (!completed) {
            // Not ready to process closure yet - the camera activity might be refreshing.
            // Try again later.
            scheduleRemoveCameraId(cameraAppInfo.mCameraId);
        }
    }

    @Nullable
    Integer getCameraFacing(@NonNull ActivityRecord activity) {
        final String cameraId = mAppCompatCameraStateStrategy.getActiveCameraId(activity);
        if (cameraId == null) {
            return null;
        }
        if (!fetchCameraCharacteristics(cameraId)) {
            return null;
        }

        return mAvailableCameraCharacteristics.get(cameraId).mCameraFacing;
    }

    /**
     * Checks whether the rotate-and-crop mode - a certain number of degrees - is supported on
     * Camera HAL.
     *
     * <p>This method with find which camera does the current activity use, and check supported
     * rotate-and-crop degrees.
     */
    boolean isRotateAndCropModeSupported(@NonNull ActivityRecord activity, int rotateAndCropMode) {
        final String cameraId = mAppCompatCameraStateStrategy.getActiveCameraId(activity);
        return cameraId != null && isRotateAndCropModeSupported(cameraId, rotateAndCropMode);
    }

    private boolean isRotateAndCropModeSupported(@NonNull String cameraId, int rotateAndCropMode) {
        if (!fetchCameraCharacteristics(cameraId)) {
            return false;
        }

        return mAvailableCameraCharacteristics.get(cameraId).mAvailableRotateAndCropModes
                .contains(rotateAndCropMode);
    }

    @Nullable
    String getCameraId(@NonNull ActivityRecord activity) {
        return mAppCompatCameraStateStrategy.getActiveCameraId(activity);
    }

    @Nullable
    AvailableCameraCharacteristics getAvailableCameraCharacteristics(@NonNull String cameraId) {
        return fetchCameraCharacteristics(cameraId)
                ? mAvailableCameraCharacteristics.get(cameraId) : null;
    }

    /**
     * Queries {@link CameraManager} for relevant {@link CameraCharacteristics} for given camera.
     *
     * <p>This method will skip querying values if they are cached in
     * {@link CameraStateMonitor#mAvailableCameraCharacteristics}.
     *
     * @return whether camera characteristics are now available in
     * {@link CameraStateMonitor#mAvailableCameraCharacteristics}. Value {@code false} can happen if
     * camera has been disconnected.
     */
    private boolean fetchCameraCharacteristics(@NonNull String cameraId) {
        if (mCameraManager != null && !mAvailableCameraCharacteristics.containsKey(cameraId)) {
            try {
                final CameraCharacteristics characteristics =
                        mCameraManager.getCameraCharacteristics(cameraId);
                final int cameraFacing = characteristics.get(CameraCharacteristics.LENS_FACING);
                final int[] availableRotateAndCropModes = characteristics
                        .get(CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES);
                final ArraySet<Integer> modes = new ArraySet<>();
                if (availableRotateAndCropModes != null) {
                    for (int i = 0; i < availableRotateAndCropModes.length; i++) {
                        modes.add(availableRotateAndCropModes[i]);
                    }
                }
                final Integer sensorOrientation = characteristics
                        .get(CameraCharacteristics.SENSOR_ORIENTATION);
                mAvailableCameraCharacteristics.put(cameraId,
                        new AvailableCameraCharacteristics(cameraFacing, modes,
                                sensorOrientation != null ? sensorOrientation : -1));
            } catch (IllegalArgumentException | CameraAccessException e) {
                Slog.w(TAG, "Unable to access camera to check available rotate-and-crop modes.");
                return false;
            }
        }

        return true;
    }

    @NonNull
    @Override
    public String toString() {
        return mAppCompatCameraStateStrategy.toString();
    }

    /** Encapsulates camera characteristics for a specific camera device. */
    static class AvailableCameraCharacteristics {
        /** Which camera buffer rotations are supported by camera HAL or camera framework.
         *
         * <p>Values are prefixed with {@code CameraMetadata.SCALER_ROTATE_AND_CROP_}, and possible
         * values are NONE, 90, 180, 270, AUTO. Values from NONE to 270 correspond to
         * {@link ROTATION_0} to {@link ROTATION_270}. AUTO is not relevant for this use-case.
         */
        @NonNull
        final ArraySet<Integer> mAvailableRotateAndCropModes;
        final int mSensorOrientation;
        final int mCameraFacing;

        AvailableCameraCharacteristics(int cameraFacing,
                @NonNull ArraySet<Integer> availableRotateAndCropModes, int sensorOrientation) {
            mCameraFacing = cameraFacing;
            mAvailableRotateAndCropModes = availableRotateAndCropModes;
            mSensorOrientation = sensorOrientation;
        }

        @Override
        public String toString() {
            return "AvailableCameraCharacteristics{"
                    + "mCameraFacing=" + mCameraFacing
                    + ", mAvailableRotateAndCropModes=" + mAvailableRotateAndCropModes
                    + ", mSensorOrientation=" + mSensorOrientation
                    + '}';
        }
    }
}
