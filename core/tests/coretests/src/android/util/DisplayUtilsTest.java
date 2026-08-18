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

package android.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.view.Display;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class DisplayUtilsTest {

    @Test
    public void testGetMaximumResolutionDisplayMode() {
        assertNull(DisplayUtils.getMaximumResolutionDisplayMode(null));
        assertNull(DisplayUtils.getMaximumResolutionDisplayMode(new Display.Mode[0]));

        Display.Mode mode1 = new Display.Mode(1, 1080, 1920, 60.0f);
        Display.Mode mode2 = new Display.Mode(2, 1440, 2560, 60.0f);
        Display.Mode mode3 = new Display.Mode(3, 720, 1280, 60.0f);

        Display.Mode max = DisplayUtils.getMaximumResolutionDisplayMode(
                new Display.Mode[]{mode1, mode2, mode3});
        assertEquals(mode2, max);
    }

    @Test
    public void testGetPhysicalPixelDisplaySizeRatio() {
        assertEquals(1.0f,
                DisplayUtils.getPhysicalPixelDisplaySizeRatio(1080, 1920, 1080, 1920), 0.001f);
        assertEquals(0.5f,
                DisplayUtils.getPhysicalPixelDisplaySizeRatio(1080, 1920, 540, 960), 0.001f);
    }
}
