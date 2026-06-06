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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.content.theming.ThemeSettings;
import android.content.theming.ThemeStyle;
import android.graphics.Color;
import android.os.Parcel;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Instant;

@RunWith(AndroidJUnit4.class)
public class ThemeSettingsTests {
    @Test
    public void testBuilder_wallpaper() {
        Instant testStart = Instant.now();
        ThemeSettings settings = ThemeSettings.builder()
                .tonalSpot()
                .buildFromWallpaper();

        assertThat(settings.themeStyle()).isEqualTo(ThemeStyle.TONAL_SPOT);
        assertThat(settings.isWallpaperSeed()).isTrue();
        assertThat(settings.seedColors()).isEmpty();
        assertThat(settings.timeStamp()).isAtLeast(testStart);
    }

    @Test
    public void testBuilder_preset() {
        Color testColor = Color.valueOf(0xFF1A73E8);
        Instant testStart = Instant.now();

        ThemeSettings settings = ThemeSettings.builder()
                .tonalSpot()
                .buildPreset(testColor);

        assertThat(settings.themeStyle()).isEqualTo(ThemeStyle.TONAL_SPOT);
        assertThat(settings.isWallpaperSeed()).isFalse();
        assertThat(settings.seedColors().getFirst()).isEqualTo(testColor);
        assertThat(settings.timeStamp()).isAtLeast(testStart);
    }

    @Test
    public void testBuilder_multiSeed() {
        Color color1 = Color.valueOf(Color.RED);
        Color color2 = Color.valueOf(Color.BLUE);
        ThemeSettings settings = ThemeSettings.builder()
                .cmf()
                .buildPreset(color1, color2);

        assertThat(settings.seedColors()).containsExactly(color1, color2).inOrder();
        assertThat(settings.seedColors().getFirst()).isEqualTo(color1);
    }

    @Test
    public void testBuilder_autoWithSeeds() {
        Color seed = Color.valueOf(Color.GREEN);
        ThemeSettings settings = ThemeSettings.builder()
                .tonalSpot()
                .buildFromWallpaper(seed);

        assertThat(settings.isWallpaperSeed()).isTrue();
        assertThat(settings.seedColors()).containsExactly(seed);
    }

    @Test
    public void testBuilder_cmfAutoWithSeeds() {
        Color seed1 = Color.valueOf(Color.GREEN);
        Color seed2 = Color.valueOf(Color.YELLOW);
        ThemeSettings settings = ThemeSettings.builder()
                .cmf()
                .buildFromWallpaper(seed1, seed2);

        assertThat(settings.isWallpaperSeed()).isTrue();
        assertThat(settings.seedColors()).containsExactly(seed1, seed2).inOrder();
    }

    @Test
    public void testParcel_roundTrip() {
        // Test wallpaper
        ThemeSettings originalWallpaper = ThemeSettings.builder()
                .vibrant()
                .buildFromWallpaper();
        Parcel wallpaperParcel = Parcel.obtain();
        originalWallpaper.writeToParcel(wallpaperParcel, 0);
        wallpaperParcel.setDataPosition(0);
        ThemeSettings unparceledWallpaper = ThemeSettings.CREATOR.createFromParcel(
                wallpaperParcel);
        wallpaperParcel.recycle();
        assertThat(unparceledWallpaper.themeStyle()).isEqualTo(originalWallpaper.themeStyle());
        assertThat(unparceledWallpaper.isWallpaperSeed()).isEqualTo(
                originalWallpaper.isWallpaperSeed());
        assertThat(unparceledWallpaper.seedColors())
                .isEqualTo(originalWallpaper.seedColors());
        assertThat(unparceledWallpaper.timeStamp().toEpochMilli()).isAtLeast(
                originalWallpaper.timeStamp().toEpochMilli());

        // Test multi-seed
        Color color1 = Color.valueOf(Color.GREEN);
        Color color2 = Color.valueOf(Color.YELLOW);
        ThemeSettings originalMulti = ThemeSettings.builder()
                .cmf()
                .buildPreset(color1, color2);
        Parcel multiParcel = Parcel.obtain();
        originalMulti.writeToParcel(multiParcel, 0);
        multiParcel.setDataPosition(0);
        ThemeSettings unparceledMulti = ThemeSettings.CREATOR.createFromParcel(multiParcel);
        multiParcel.recycle();
        assertThat(unparceledMulti.seedColors()).isEqualTo(originalMulti.seedColors());
    }

    @Test
    public void testBuilder_preset_withInvalidColor_throwsException() {
        assertThrows(IllegalArgumentException.class,
                () -> ThemeSettings.builder()
                        .tonalSpot()
                        .buildPreset(Color.valueOf(Color.TRANSPARENT)));
    }
}
