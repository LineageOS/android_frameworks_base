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

package com.android.server.theming;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.WallpaperColors;
import android.content.theming.ThemeStyle;
import android.graphics.Color;

import com.android.internal.annotations.VisibleForTesting;
import com.android.systemui.monet.ColorScheme;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Unified representation of seed colors in the theming subsystem.
 */
@Hide
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
public class ThemeSeeds {

    @NonNull
    private final List<Color> mSeeds;

    protected ThemeSeeds(@Nullable List<Color> seeds) {
        mSeeds = (seeds == null || seeds.isEmpty()) ? List.of() : seeds.stream().filter(
                Objects::nonNull).toList();
    }

    boolean containsAll(@Nullable ThemeSeeds other) {
        if (other == null || other.mSeeds.isEmpty() || mSeeds.isEmpty()) {
            return false;
        }
        return mSeeds.containsAll(other.mSeeds);
    }

    /**
     * Returns all raw seeds without truncation or padding.
     */
    @NonNull
    List<Color> getAllSeeds() {
        return mSeeds;
    }

    /**
     * Returns seeds padded or truncated to the required count for the given theme style.
     */
    @NonNull
    List<Color> getSeedsForStyle(@ThemeStyle.Type int style) {
        return padOrTruncate(ThemeStyle.getRequiredSeedCount(style));
    }

    @NonNull
    private List<Color> padOrTruncate(int count) {
        if (mSeeds.isEmpty() || count <= 0) return List.of();
        List<Color> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            result.add(i < mSeeds.size() ? mSeeds.get(i) : mSeeds.get(0));
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public boolean equals(Object o) {
        return (this == o) || (o instanceof ThemeSeeds that && Objects.equals(mSeeds, that.mSeeds));
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(mSeeds);
    }

    @NonNull
    @Override
    public String toString() {
        return mSeeds.stream().map(c -> String.format("\"#%08X\"", c.toArgb())).collect(
                Collectors.joining(", ", "[", "]"));
    }

    // --- Factories ---

    @NonNull
    static ThemeSeeds of(@Nullable Color... colors) {
        return new ThemeSeeds(
                colors == null || colors.length == 0 ? List.of() : Arrays.asList(colors));
    }

    @NonNull
    static ThemeSeeds of(@Nullable List<Color> colors) {
        return new ThemeSeeds(colors);
    }

    // --- Subtypes ---

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public static final class Wallpaper extends ThemeSeeds {
        Wallpaper(@Nullable WallpaperColors colors) {
            super(colors == null ? List.of() : ColorScheme.getSeedColors(colors).stream().map(
                    Color::valueOf).toList());
        }
    }
}
