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
 * limitations under the License
 */

package com.android.server.appwidget;

import static com.google.common.truth.Truth.assertThat;

import android.appwidget.AppWidgetProviderInfo;
import android.util.Pair;
import android.util.SparseArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.appwidget.AppWidgetPreviewUtil.PreviewHolder;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class AppWidgetPreviewUtilTest {

    private static final int HOME = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN;   // 1
    private static final int KEYGUARD = AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD; // 2
    private static final int SEARCH = AppWidgetProviderInfo.WIDGET_CATEGORY_SEARCHBOX;  // 4
    private static final int HOME_KEYGUARD = HOME | KEYGUARD;                           // 3

    private final PreviewHolder mHolder1 = new PreviewHolder(null, new byte[]{1});
    private final PreviewHolder mHolder2 = new PreviewHolder(null, new byte[]{2});
    private final PreviewHolder mHolder3 = new PreviewHolder(null, new byte[]{3});

    @Test
    public void testSetGeneratedPreview() {
        SparseArray<PreviewHolder> previews = new SparseArray<>();

        // 1. Initial set: HOME -> mHolder1
        previews = AppWidgetPreviewUtil.setGeneratedPreview(previews, HOME, mHolder1);
        assertThat(previews.size()).isEqualTo(1);
        assertThat(previews.get(HOME)).isEqualTo(mHolder1);

        // 2. Overwrite: HOME -> mHolder2
        previews = AppWidgetPreviewUtil.setGeneratedPreview(previews, HOME, mHolder2);
        assertThat(previews.size()).isEqualTo(1);
        assertThat(previews.get(HOME)).isEqualTo(mHolder2);

        // 3. Add disjoint: KEYGUARD -> mHolder2
        previews = AppWidgetPreviewUtil.setGeneratedPreview(previews, KEYGUARD, mHolder2);
        assertThat(previews.size()).isEqualTo(2);
        assertThat(previews.get(HOME)).isEqualTo(mHolder2);
        assertThat(previews.get(KEYGUARD)).isEqualTo(mHolder2);

        // 4. Overwrite combined: HOME_KEYGUARD -> mHolder3
        // This should overwrite both HOME and KEYGUARD entries since HOME_KEYGUARD (3) overlaps
        // with both.
        previews = AppWidgetPreviewUtil.setGeneratedPreview(previews, HOME_KEYGUARD, mHolder3);
        assertThat(previews.size()).isEqualTo(1);
        assertThat(previews.get(HOME_KEYGUARD)).isEqualTo(mHolder3);
        assertThat(previews.get(HOME)).isNull();
        assertThat(previews.get(KEYGUARD)).isNull();
    }

    @Test
    public void testRemoveGeneratedPreview() {
        SparseArray<PreviewHolder> previews = new SparseArray<>();
        previews.put(HOME_KEYGUARD, mHolder3); // Start with combined entry 3 -> mHolder3
        previews.put(SEARCH, mHolder1);       // And 4 -> mHolder1

        // 1. Remove KEYGUARD from the map.
        // It should subtract KEYGUARD from HOME_KEYGUARD (3 -> 1), and leave SEARCH (4) untouched.
        Pair<Boolean, SparseArray<PreviewHolder>> result =
                AppWidgetPreviewUtil.removeGeneratedPreview(previews, KEYGUARD);

        assertThat(result.first).isTrue();
        SparseArray<PreviewHolder> updated = result.second;
        assertThat(updated.size()).isEqualTo(2);
        assertThat(updated.get(HOME)).isEqualTo(mHolder3); // 3 became 1 (HOME)
        assertThat(updated.get(SEARCH)).isEqualTo(mHolder1);
        assertThat(updated.get(KEYGUARD)).isNull();

        // 2. Remove HOME from HOME -> drops the entry
        result = AppWidgetPreviewUtil.removeGeneratedPreview(updated, HOME);
        assertThat(result.first).isTrue();
        updated = result.second;
        assertThat(updated.size()).isEqualTo(1);
        assertThat(updated.get(SEARCH)).isEqualTo(mHolder1);
        assertThat(updated.get(HOME)).isNull();

        // 3. Remove non-existent category (KEYGUARD from SEARCH map -> no-op)
        result = AppWidgetPreviewUtil.removeGeneratedPreview(updated, KEYGUARD);
        assertThat(result.first).isFalse();
        assertThat(result.second.size()).isEqualTo(1);
        assertThat(result.second.get(SEARCH)).isEqualTo(mHolder1);
    }
}
