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

import android.annotation.Hide;
import android.annotation.Nullable;
import android.content.theming.ThemeStyle;

import com.android.internal.annotations.VisibleForTesting;

import java.io.PrintWriter;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Represents the immutable theme state for a specific user.
 * <p>
 * This class encapsulates attributes like seed colors, style, contrast, and associated user
 * profiles. This record provides a convenient way to store and update the theme-related
 * settings for a user, ensuring immutability and ease of comparison between different states.
 * <p>
 * The 'apply' methods (e.g., {@code applySeedColor}, {@code applyStyle}) are designed to
 * return the same {@code ThemeState} instance if no changes are made. This facilitates
 * efficient comparison between pending and current states, allowing for optimized theme updates.
 *
 * @param userId        The ID of the user.
 * @param isSetup       {@code true} if the user has completed the setup wizard.
 * @param seeds    The seed colors used for theme generation.
 * @param contrast      The user-selected contrast level.
 * @param style         The theme style, e.g., TONAL_SPOT, VIBRANT.
 * @param blackTheme    {@code true} if the dark theme uses pure black surfaces.
 * @param childProfiles A set of user IDs for associated profiles.
 * @param timeStamp     A timestamp also used to force updates.
 */
@Hide
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
public record ThemeState(
        int userId,
        boolean isSetup,
        ThemeSeeds seeds,
        float contrast,
        int style,
        boolean blackTheme,
        Set<Integer> childProfiles,
        long timeStamp
) {
    ThemeState(int userId, boolean isSetup, ThemeSeeds seeds, float contrast,
            @ThemeStyle.Type Integer style, boolean blackTheme, Set<Integer> childProfiles,
            long timeStamp) {
        this(userId, isSetup, seeds == null ? ThemeSeeds.of() : seeds,
                contrast, style == null ? 0 : style, blackTheme,
                Collections.unmodifiableSet(new HashSet<>(childProfiles)),
                timeStamp); // Delegates to canonical
    }

    ThemeState withSeedColors(ThemeSeeds newSeedColors) {
        if (Objects.equals(seeds, newSeedColors)) {
            return this;
        }

        return new ThemeState(
                userId,
                isSetup,
                newSeedColors,
                contrast,
                style,
                blackTheme,
                childProfiles,
                timeStamp
        );
    }

    ThemeState withStyle(@Nullable @ThemeStyle.Type Integer newStyle) {
        if (newStyle == null || newStyle.equals(style)) {
            return this;
        }

        return new ThemeState(
                userId,
                isSetup,
                seeds,
                contrast,
                newStyle,
                blackTheme,
                childProfiles,
                timeStamp
        );
    }

    ThemeState withContrast(float newContrast) {
        if (contrast == newContrast) {
            return this;
        }

        return new ThemeState(
                userId,
                isSetup,
                seeds,
                newContrast,
                style,
                blackTheme,
                childProfiles,
                timeStamp
        );
    }

    ThemeState withBlackTheme(boolean newBlackTheme) {
        if (blackTheme == newBlackTheme) {
            return this;
        }

        return new ThemeState(
                userId,
                isSetup,
                seeds,
                contrast,
                style,
                newBlackTheme,
                childProfiles,
                timeStamp
        );
    }

    ThemeState removeProfile(int profileId) {
        if (!childProfiles.contains(profileId)) {
            return this;
        }

        HashSet<Integer> newChildProfiles = new HashSet<>(childProfiles);
        newChildProfiles.remove(profileId);

        return new ThemeState(
                userId,
                isSetup,
                seeds,
                contrast,
                style,
                blackTheme,
                newChildProfiles,
                timeStamp
        );
    }

    ThemeState withSetupComplete() {
        if (isSetup) {
            return this;
        }

        return new ThemeState(
                userId,
                true,
                seeds,
                contrast,
                style,
                blackTheme,
                childProfiles,
                timeStamp
        );
    }

    ThemeState addProfile(int profileId) {
        if (childProfiles.contains(profileId)) {
            return this;
        }

        HashSet<Integer> newChildProfiles = new HashSet<>(childProfiles);
        newChildProfiles.add(profileId);

        return new ThemeState(
                userId,
                isSetup,
                seeds,
                contrast,
                style,
                blackTheme,
                Collections.unmodifiableSet(newChildProfiles),
                timeStamp
        );
    }

    // Use this to cause a difference between states, forcing an update.
    ThemeState withTimeStamp() {
        return new ThemeState(
                userId,
                true,
                seeds,
                contrast,
                style,
                blackTheme,
                childProfiles,
                System.currentTimeMillis()
        );
    }

    @Override
    public String toString() {
        return "{" + "\"userId\":" + userId + "," + "\"isSetup\":" + isSetup + "," + "\"seeds\":"
                + seeds + "," + "\"contrast\":" + contrast + "," + "\"style\":\""
                + ThemeStyle.toString(style) + "\"," + "\"blackTheme\":" + blackTheme + ","
                + "\"childProfiles\":" + childProfiles + "," + "\"timeStamp\":" + timeStamp + "}";
    }

    /**
     * Dumps the current state of the ThemeState to the provided PrintWriter.
     *
     * @param pw     The PrintWriter to dump the state to.
     * @param prefix A prefix to prepend to each line for indentation.
     */
    void dump(PrintWriter pw, String prefix) {
        pw.println(prefix + "seeds: " + seeds);
        pw.println(prefix + "contrast: " + contrast);
        pw.println(prefix + "style: " + ThemeStyle.toString(style));
        pw.println(prefix + "blackTheme: " + blackTheme);
        pw.println(prefix + "childProfiles: " + childProfiles);
        pw.println(prefix + "timeStamp: " + timeStamp);
    }
}
