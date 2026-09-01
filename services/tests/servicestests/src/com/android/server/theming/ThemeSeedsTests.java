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

import static com.google.common.truth.Truth.assertThat;

import android.app.WallpaperColors;
import android.graphics.Color;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class ThemeSeedsTests {

    private static final Color RED = Color.valueOf(Color.RED);
    private static final Color BLUE = Color.valueOf(Color.BLUE);
    private static final Color GREEN = Color.valueOf(Color.GREEN);

    @Test
    public void nullSeeds_createsEmptyInstance() {
        ThemeSeeds seeds = new ThemeSeeds.Wallpaper(null);
        assertThat(seeds.getAllSeeds()).isEmpty();
        assertThat(seeds.toString()).isEqualTo("[]");
    }

    @Test
    public void wallpaper_extractsSeedsFromWallpaperColors() {
        WallpaperColors colors = new WallpaperColors(Color.valueOf(Color.RED),
                Color.valueOf(Color.BLUE), null);
        ThemeSeeds wallpaper = new ThemeSeeds.Wallpaper(colors);
        assertThat(wallpaper.getAllSeeds()).isNotEmpty();
    }

    @Test
    public void matches_themeSeeds() {
        ThemeSeeds seeds = ThemeSeeds.of(BLUE, RED, GREEN);
        ThemeSeeds matching = ThemeSeeds.of(BLUE, RED);
        ThemeSeeds nonMatching = ThemeSeeds.of(Color.valueOf(Color.YELLOW));
        ThemeSeeds empty = ThemeSeeds.of();

        assertThat(seeds.containsAll(matching)).isTrue();
        assertThat(seeds.containsAll(nonMatching)).isFalse();
        assertThat(seeds.containsAll(empty)).isFalse();
        assertThat(seeds.containsAll(null)).isFalse();
    }

    @Test
    public void getSeedsForStyle_truncatesPadsAndHandlesEmpty() {
        ThemeSeeds seeds = ThemeSeeds.of(BLUE, RED, GREEN);
        // CMF requires 2 seeds -> truncated to 2
        assertThat(seeds.getSeedsForStyle(android.content.theming.ThemeStyle.CMF)).containsExactly(
                BLUE, RED).inOrder();
        // TONAL_SPOT requires 1 seed -> truncated to 1
        assertThat(seeds.getSeedsForStyle(
                android.content.theming.ThemeStyle.TONAL_SPOT)).containsExactly(BLUE).inOrder();

        // Single seed padded to 2 for CMF
        ThemeSeeds singleSeed = ThemeSeeds.of(BLUE);
        assertThat(singleSeed.getSeedsForStyle(
                android.content.theming.ThemeStyle.CMF)).containsExactly(BLUE, BLUE).inOrder();

        // Empty seeds returns empty
        assertThat(
                ThemeSeeds.of().getSeedsForStyle(android.content.theming.ThemeStyle.CMF)).isEmpty();
    }

    @Test
    public void getAllSeeds_returnsAllRawSeeds() {
        ThemeSeeds seeds = ThemeSeeds.of(BLUE, RED, GREEN);
        assertThat(seeds.getAllSeeds()).containsExactly(BLUE, RED, GREEN).inOrder();
    }

    @Test
    public void toString_formatsAsJson() {
        ThemeSeeds seeds = ThemeSeeds.of(BLUE, RED);
        assertThat(seeds.toString()).isEqualTo("[\"#FF0000FF\", \"#FFFF0000\"]");
    }

    @Test
    public void equals_and_hashCode_comparesUnderlyingSeeds() {
        ThemeSeeds seeds = ThemeSeeds.of(BLUE, RED);
        ThemeSeeds base = ThemeSeeds.of(BLUE, RED);
        ThemeSeeds different = ThemeSeeds.of(BLUE);

        assertThat(seeds).isEqualTo(base);
        assertThat(seeds.hashCode()).isEqualTo(base.hashCode());

        assertThat(seeds).isNotEqualTo(different);
    }

    @Test
    public void factories_of() {
        ThemeSeeds baseOf = ThemeSeeds.of(BLUE, RED);
        assertThat(baseOf.getAllSeeds()).containsExactly(BLUE, RED).inOrder();

        ThemeSeeds listOf = ThemeSeeds.of(List.of(BLUE, RED));
        assertThat(listOf.getAllSeeds()).containsExactly(BLUE, RED).inOrder();

        ThemeSeeds withNulls = ThemeSeeds.of(BLUE, null, RED);
        assertThat(withNulls.getAllSeeds()).containsExactly(BLUE, RED).inOrder();
        assertThat(withNulls.toString()).isEqualTo("[\"#FF0000FF\", \"#FFFF0000\"]");

        ThemeSeeds onlyNull = ThemeSeeds.of((Color) null);
        assertThat(onlyNull.getAllSeeds()).isEmpty();

        ThemeSeeds nullArray = ThemeSeeds.of((Color[]) null);
        assertThat(nullArray.getAllSeeds()).isEmpty();
    }
}
