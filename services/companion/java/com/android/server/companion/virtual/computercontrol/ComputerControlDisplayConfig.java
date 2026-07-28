/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.server.companion.virtual.computercontrol;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.res.Resources;
import android.hardware.display.DisplayManagerGlobal;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Slog;
import android.view.DisplayInfo;
import android.view.Surface;

import com.android.internal.R;

/**
 * Encapsulates pre-validated OEM and RRO configuration for the Computer Control virtual display,
 * including reference display address and custom dimensions.
 */
record ComputerControlDisplayConfig(
        @Nullable String referenceDisplayAddress,
        int customWidth,
        int customHeight,
        int customDensityDpi) {
    private static final String TAG = "ComputerControlDisplayConfig";

    // Minimum screen width (sw320dp) for handheld Android app compatibility.
    private static final int MIN_DISPLAY_DIMENSION_DP = DisplayMetrics.DENSITY_XHIGH; // 320
    // 4K UHD upper limit (3840x2160) to avoid buffer limits.
    private static final int MAX_DISPLAY_DIMENSION_PX = 3840;
    private static final int MIN_DISPLAY_DENSITY_DPI = DisplayMetrics.DENSITY_LOW; // 120
    private static final int MAX_DISPLAY_DENSITY_DPI = DisplayMetrics.DENSITY_XXXHIGH; // 640

    // Standard default density used when OEM custom display dimensions are configured
    // without explicit density.
    private static final int DEFAULT_CUSTOM_DENSITY_DPI = DisplayMetrics.DENSITY_XHIGH; // 320 dpi

    static final ComputerControlDisplayConfig EMPTY_DISPLAY_CONFIG =
            new ComputerControlDisplayConfig(/* referenceDisplayAddress= */ null, -1, -1, -1);

    record DisplayArgs(int width, int height, int densityDpi) {}

    boolean hasCustomDimensions() {
        return customWidth > 0 && customHeight > 0;
    }

    @NonNull
    DisplayArgs loadDisplayArgs(
            @NonNull DisplayManagerGlobal displayManagerGlobal, int mainDisplayId) {
        if (hasCustomDimensions()) {
            Slog.i(TAG, "Using custom virtual display dimensions from config: " + customWidth
                    + "x" + customHeight + " dpi=" + customDensityDpi);
            return new DisplayArgs(customWidth, customHeight, customDensityDpi);
        }
        DisplayInfo refDisplayInfo = getTargetDisplayInfo(displayManagerGlobal, mainDisplayId);
        int densityDpi = refDisplayInfo.logicalDensityDpi;
        int displayWidth;
        int displayHeight;
        if (refDisplayInfo.rotation == Surface.ROTATION_90
                || refDisplayInfo.rotation == Surface.ROTATION_270) {
            displayWidth = refDisplayInfo.logicalHeight;
            displayHeight = refDisplayInfo.logicalWidth;
        } else {
            displayWidth = refDisplayInfo.logicalWidth;
            displayHeight = refDisplayInfo.logicalHeight;
        }
        return new DisplayArgs(displayWidth, displayHeight, densityDpi);
    }

    private DisplayInfo getTargetDisplayInfo(
            DisplayManagerGlobal displayManagerGlobal, int mainDisplayId) {
        if (TextUtils.isEmpty(referenceDisplayAddress)) {
            Slog.i(TAG, "No configured reference display, using main display " + mainDisplayId
                    + " for Computer Control virtual display dimensions");
            return displayManagerGlobal.getDisplayInfo(mainDisplayId);
        }
        long configAddress = Long.parseLong(referenceDisplayAddress);
        int[] displayIds = displayManagerGlobal.getDisplayIds(/* includeDisabled= */ true);
        for (int i = 0; i < displayIds.length; i++) {
            DisplayInfo info = displayManagerGlobal.getDisplayInfo(displayIds[i]);
            if (info != null && info.address != null) {
                long physicalId = info.address.getPhysicalDisplayId();
                if (physicalId == configAddress) {
                    Slog.i(TAG,
                            "Using configured reference display " + displayIds[i]
                                    + " (physical address: " + referenceDisplayAddress
                                    + ") for Computer Control virtual display dimensions");
                    return info;
                }
            }
        }
        return displayManagerGlobal.getDisplayInfo(mainDisplayId);
    }

    @NonNull
    static ComputerControlDisplayConfig loadFromResources(@NonNull Context context) {
        final String referenceDisplayAddress = context.getString(
                R.string.config_computerControlReferenceDisplayPhysicalAddress);
        final Resources res = context.getResources();
        final int width = res.getInteger(
                R.integer.config_computerControlVirtualDisplayWidth);
        final int height = res.getInteger(
                R.integer.config_computerControlVirtualDisplayHeight);
        final int densityInput = res.getInteger(
                R.integer.config_computerControlVirtualDisplayDensityDpi);

        if (!TextUtils.isEmpty(referenceDisplayAddress)) {
            if (width > 0 || height > 0 || densityInput > 0) {
                Slog.i(TAG, "Reference display address configured (" + referenceDisplayAddress
                        + "); ignoring custom virtual display dimensions (" + width + "x"
                        + height + " dpi=" + densityInput + ").");
            }
            return new ComputerControlDisplayConfig(referenceDisplayAddress, -1, -1, -1);
        }

        if (width <= 0 && height <= 0) {
            return EMPTY_DISPLAY_CONFIG;
        }
        if (width <= 0 || height <= 0) {
            Slog.w(TAG, "Incomplete custom virtual display dimensions in config: width="
                    + width + " height=" + height + " dpi=" + densityInput
                    + ". Both width and height must be > 0. Falling back to reference display.");
            return EMPTY_DISPLAY_CONFIG;
        }

        final int densityDpi = densityInput > 0 ? densityInput : DEFAULT_CUSTOM_DENSITY_DPI;
        final int minEdgePx = Math.min(width, height);
        final int minEdgeDp = (minEdgePx * DisplayMetrics.DENSITY_DEFAULT) / densityDpi;
        final boolean validDimensions = width <= MAX_DISPLAY_DIMENSION_PX
                && height <= MAX_DISPLAY_DIMENSION_PX
                && minEdgeDp >= MIN_DISPLAY_DIMENSION_DP
                && densityDpi >= MIN_DISPLAY_DENSITY_DPI
                && densityDpi <= MAX_DISPLAY_DENSITY_DPI;

        if (validDimensions) {
            Slog.i(TAG, "Configured custom virtual display dimensions: " + width + "x" + height
                    + " dpi=" + densityDpi);
            return new ComputerControlDisplayConfig(
                    referenceDisplayAddress, width, height, densityDpi);
        } else {
            Slog.w(TAG, "Invalid custom virtual display dimensions in config: " + width + "x"
                    + height + " dpi=" + densityDpi
                    + " (must be <= 3840px, smallest width >= 320dp, density 120-640)."
                    + " Falling back to reference display.");
            return EMPTY_DISPLAY_CONFIG;
        }
    }
}
