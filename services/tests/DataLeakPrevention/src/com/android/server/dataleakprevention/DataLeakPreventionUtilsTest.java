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

package com.android.server.dataleakprevention;

import static com.google.common.truth.Truth.assertThat;

import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Tests for {@link DataLeakPreventionUtils}. */
@RunWith(AndroidJUnit4.class)
public class DataLeakPreventionUtilsTest {

    @Test
    public void testIsContentUri_withContentScheme_returnsTrue() {
        Uri contentUri = Uri.parse("content://com.example/test");
        assertThat(DataLeakPreventionUtils.isContentUri(contentUri)).isTrue();
    }

    @Test
    public void testIsContentUri_withNonContentScheme_returnsFalse() {
        Uri httpUri = Uri.parse("https://www.example.com");
        assertThat(DataLeakPreventionUtils.isContentUri(httpUri)).isFalse();

        Uri fileUri = Uri.parse("file:///path/to/file");
        assertThat(DataLeakPreventionUtils.isContentUri(fileUri)).isFalse();
    }

    @Test
    public void testIsContentUri_withNullUri_returnsFalse() {
        assertThat(DataLeakPreventionUtils.isContentUri(null)).isFalse();
    }
}
