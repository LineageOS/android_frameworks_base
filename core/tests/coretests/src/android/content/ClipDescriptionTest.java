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

package android.content;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Build/Install/Run:
 *  atest FrameworksCoreTests:ClipDescriptionTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ClipDescriptionTest {

    @Test
    public void testContainsContentUri_whenConstructedWithContentUri() {
        final ClipData clipData = ClipData.newRawUri("label", Uri.parse("content://foo"));
        assertTrue(clipData.getDescription().containsContentUri());
    }

    @Test
    public void testContainsContentUri_whenConstructedWithNonContentUri() {
        final ClipData clipData = ClipData.newRawUri("label", Uri.parse("https://foo"));
        assertFalse(clipData.getDescription().containsContentUri());
    }

    @Test
    public void testContainsContentUri_whenConstructedWithNonUri() {
        final ClipData clipData = ClipData.newPlainText("label", "text");
        assertFalse(clipData.getDescription().containsContentUri());
    }

    @Test
    public void testContainsContentUri_whenAddingContentUri() {
        final ClipData clipData = ClipData.newPlainText("label", "text");
        clipData.addItem(new ClipData.Item(Uri.parse("content://foo")));
        assertTrue(clipData.getDescription().containsContentUri());
    }

    @Test
    public void testContainsContentUri_whenAddingNonContentUri() {
        final ClipData clipData = ClipData.newPlainText("label", "text");
        clipData.addItem(new ClipData.Item(Uri.parse("https://foo")));
        assertFalse(clipData.getDescription().containsContentUri());
    }

    @Test
    public void testContainsContentUri_whenAddingNonUri() {
        final ClipData clipData = ClipData.newPlainText("label", "text");
        clipData.addItem(new ClipData.Item("text"));
        assertFalse(clipData.getDescription().containsContentUri());
    }
}
