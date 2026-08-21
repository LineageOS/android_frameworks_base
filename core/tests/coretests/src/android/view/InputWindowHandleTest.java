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

package android.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.Binder;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link InputWindowHandle}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class InputWindowHandleTest {

    @Test
    public void testVerifiedTransparentRegion_defaultEmpty() {
        InputWindowHandle handle = new InputWindowHandle(
                new InputApplicationHandle(new Binder(), "test", 500), 0);
        assertNotNull(handle.verifiedTransparentRegion);
        assertTrue(handle.verifiedTransparentRegion.isEmpty());
    }

    @Test
    public void testCopyConstructor_copiesVerifiedTransparentRegion() {
        InputWindowHandle handle = new InputWindowHandle(
                new InputApplicationHandle(new Binder(), "test", 500), 0);
        handle.name = "TestWindow";
        handle.verifiedTransparentRegion.set(new Rect(10, 20, 100, 200));

        InputWindowHandle copy = new InputWindowHandle(handle);
        assertEquals(handle.verifiedTransparentRegion, copy.verifiedTransparentRegion);
        assertEquals(new Rect(10, 20, 100, 200), copy.verifiedTransparentRegion.getBounds());
    }

    @Test
    public void testToString_containsVerifiedTransparentRegion() {
        InputWindowHandle handle = new InputWindowHandle(
                new InputApplicationHandle(new Binder(), "test", 500), 0);
        handle.name = "TestWindow";
        handle.verifiedTransparentRegion.set(new Rect(10, 20, 100, 200));

        String str = handle.toString();
        assertTrue(str.contains("verifiedTransparentRegion="));
        assertTrue(str.contains(handle.verifiedTransparentRegion.toString()));
    }
}
