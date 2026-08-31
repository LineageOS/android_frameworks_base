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

package com.android.server.theming;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.graphics.Color;
import android.os.Handler;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.wallpaper.WallpaperManagerInternal;
import com.android.systemui.monet.ColorScheme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A safe wrapper for WallpaperManagerInternal.
 * <p>
 * This class handles cases where WallpaperManager might be missing (for example in Android Auto).
 */
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
public class ThemeWallpaperManager {
    private static final String TAG = "ThemeWallpaperManager";

    @Nullable
    private final WallpaperManagerInternal mService;

    ThemeWallpaperManager() {
        this(LocalServices.getService(WallpaperManagerInternal.class));
    }

    @VisibleForTesting
    ThemeWallpaperManager(@Nullable WallpaperManagerInternal service) {
        mService = service;
    }

    /**
     * Registers a listener for wallpaper color changes.
     * If the WallpaperManager is not available, this is a no-op.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void addOnColorsChangedListener(
            @NonNull WallpaperManagerInternal.ColorsChangedCallbackInternal listener,
            @NonNull Handler handler) {
        if (mService != null) {
            mService.addOnColorsChangedListener(listener, handler);
        }
    }

    /**
     * Removes a listener for wallpaper color changes.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void removeOnColorsChangedListener(
            @NonNull WallpaperManagerInternal.ColorsChangedCallbackInternal listener) {
        if (mService != null) {
            mService.removeOnColorsChangedListener(listener);
        }
    }

    /**
     * Retrieves the current wallpaper colors.
     * Returns {@code null} if the WallpaperManager is unavailable or if no colors are set.
     */
    @Nullable
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    public WallpaperColors getWallpaperColors(
            @WallpaperManager.SetWallpaperFlags int whichWallpaper, @UserIdInt int userId) {
        if (mService == null) {
            return null;
        }
        return mService.getWallpaperColors(whichWallpaper, userId);
    }

    /**
     * Retrieves the seed color from the current system wallpaper.
     * <p>
     * This method uses {@link ColorScheme#getSeedColor(WallpaperColors)} to ensure consistency
     * with the rest of the theming system.
     *
     * @param userId The user ID to get the wallpaper color for.
     * @return The seed color, or null if no wallpaper color is available.
     */
    @Nullable
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public Integer getSeedColor(int userId) {
        WallpaperColors colors = getWallpaperColors(WallpaperManager.FLAG_SYSTEM, userId);
        if (colors == null) {
            return null;
        }
        return ColorScheme.getSeedColor(colors);
    }

    /**
     * Retrieves prioritized seed colors from the system wallpaper, truncated or padded to match
     * the requested amount.
     *
     * @param userId        The user ID.
     * @param requiredSeeds The exact number of seeds required.
     * @return A list of exactly `requiredSeeds` size, or an empty list if no wallpaper
     * colors exist.
     */
    @NonNull
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public List<Color> getSeedColors(int userId, int requiredSeeds) {
        WallpaperColors colors = getWallpaperColors(WallpaperManager.FLAG_SYSTEM, userId);
        return resolveSeedColors(colors, requiredSeeds);
    }

    /**
     * Retrieves prioritized seed colors from the provided WallpaperColors, truncated or padded
     * to match the requested amount.
     */
    @NonNull
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public List<Color> resolveSeedColors(@Nullable WallpaperColors colors, int requiredSeeds) {
        Slog.d(TAG, "Resolving seeds: " + colors + ", requiredSeeds=" + requiredSeeds);
        if (colors == null) {
            return Collections.emptyList();
        }

        List<Color> rawSeeds = ColorScheme.getSeedColors(colors).stream().map(
                Color::valueOf).toList();
        if (rawSeeds.isEmpty()) {
            return Collections.emptyList();
        }

        List<Color> finalSeeds = new ArrayList<>();
        for (int i = 0; i < requiredSeeds; i++) {
            // if more seeds are required, we fill the list with the first seed and let Material
            // Schemes resolve.
            if (i < rawSeeds.size()) {
                finalSeeds.add(rawSeeds.get(i));
            } else {
                finalSeeds.add(finalSeeds.getFirst());
            }
        }
        Slog.d(TAG, "Resolved seeds: " + finalSeeds.stream().map(
                c -> Integer.toHexString(c.toArgb())).toList());
        return finalSeeds;
    }

    /**
     * Checks if the given seed colors are all contained in the wallpaper's candidate seed colors.
     *
     * @param colors The WallpaperColors to check against.
     * @param seeds  The seed colors to check.
     * @return {@code true} if all seeds are present in the wallpaper candidates;
     * {@code false} otherwise.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public boolean containsSeeds(@Nullable WallpaperColors colors, @NonNull List<Color> seeds) {
        if (colors == null) {
            Slog.d(TAG, "containsSeeds failed: WallpaperColors is null");
            return false;
        }
        if (seeds.isEmpty()) {
            Slog.d(TAG, "containsSeeds failed: seeds list is empty");
            return false;
        }
        List<Integer> availableSeeds = ColorScheme.getSeedColors(colors);
        List<Integer> targetSeeds = seeds.stream().map(Color::toArgb).toList();
        boolean containsAll = availableSeeds.containsAll(targetSeeds);
        if (!containsAll) {
            Slog.d(TAG, "containsSeeds failed: availableSeeds=" + availableSeeds.stream().map(
                    Integer::toHexString).toList() + ", targetSeeds=" + targetSeeds.stream().map(
                    Integer::toHexString).toList());
        }
        return containsAll;
    }

    /**
     * Checks if the WallpaperManager is available on this device.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public boolean isWallpaperManagerAvailable() {
        return mService != null;
    }
}
