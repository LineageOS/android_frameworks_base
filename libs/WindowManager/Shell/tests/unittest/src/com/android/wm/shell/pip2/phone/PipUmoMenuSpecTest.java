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

package com.android.wm.shell.pip2.phone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.RequiresFlagsEnabled;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;

/**
 * Unit test against {@link PipUmoMenuSpec}.
 */
@SmallTest
@RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_UMO_EXPERIENCE)
public class PipUmoMenuSpecTest {

    private PipUmoMenuSpec mMenuSpec;

    @Before
    public void setUp() {
        mMenuSpec = new PipUmoMenuSpec();
    }

    @Test
    public void update_portrait_widthLessThan144dp_primaryActionCentered() {
        // Portrait mode, width (130dp) < 144dp
        mMenuSpec.update(130, 200, 1.0f);

        assertFalse("Scrubber should be hidden when width < 144dp",
                mMenuSpec.isScrubberVisible());
        assertFalse("Should not be start-aligned in portrait mode",
                mMenuSpec.isStartAligned());
        assertEquals("Should allow 0 regular actions when width < 144dp",
                0, mMenuSpec.getMaxRegularActionsCount());
        assertTrue("Primary action should be centered when width < 144dp",
                mMenuSpec.isPrimaryActionCentered());
    }

    @Test
    public void update_portrait_widthLessThan192dp_oneRegularAction() {
        // Portrait mode, 144dp <= width (180dp) < 192dp
        mMenuSpec.update(180, 250, 1.0f);

        assertFalse("Scrubber should be hidden when width < 192dp",
                mMenuSpec.isScrubberVisible());
        assertFalse("Should not be start-aligned in portrait mode",
                mMenuSpec.isStartAligned());
        assertEquals("Should allow only 1 regular action when width < 192dp",
                1, mMenuSpec.getMaxRegularActionsCount());
        assertFalse("Primary action should not be centered when width >= 144dp",
                mMenuSpec.isPrimaryActionCentered());
    }

    @Test
    public void update_portrait_widthAtLeast192dp_allRegularActions() {
        // Portrait mode, width (250dp) >= 192dp
        mMenuSpec.update(250, 300, 1.0f);

        assertFalse("Scrubber should be hidden when width >= 192dp",
                mMenuSpec.isScrubberVisible());
        assertFalse("Should not be start-aligned in portrait mode",
                mMenuSpec.isStartAligned());
        assertEquals("Should allow unlimited regular actions when width >= 192dp",
                Integer.MAX_VALUE, mMenuSpec.getMaxRegularActionsCount());
        assertFalse("Primary action should not be centered when width >= 192dp",
                mMenuSpec.isPrimaryActionCentered());
    }

    @Test
    public void update_landscapeWidthLessThan192dp_oneRegularAction() {
        // Landscape (width > height), width (180dp) < 192dp
        mMenuSpec.update(180, 120, 1.0f);

        assertFalse("Scrubber should be hidden in landscape when width < 192dp",
                mMenuSpec.isScrubberVisible());
        assertTrue("Should be start-aligned in landscape when width < 192dp",
                mMenuSpec.isStartAligned());
        assertEquals("Should allow only 1 regular action when landscape width < 192dp",
                1, mMenuSpec.getMaxRegularActionsCount());
    }

    @Test
    public void update_landscapeWidthBetween192dpAnd320dp_allRegularActions() {
        // Landscape (width > height), 192dp <= width (300dp) < 320dp
        mMenuSpec.update(300, 200, 1.0f);

        assertFalse("Scrubber should be hidden in landscape when width < 320dp",
                mMenuSpec.isScrubberVisible());
        assertTrue("Should be start-aligned in landscape when width < 320dp",
                mMenuSpec.isStartAligned());
        assertEquals("Should allow unlimited regular actions when landscape width >= 192dp",
                Integer.MAX_VALUE, mMenuSpec.getMaxRegularActionsCount());
    }

    @Test
    public void update_landscapeWidthLessThan320dp_scrubberHidden_startAligned() {
        // Landscape (width > height), but width < 320dp.
        // width = 319px, density = 1.0f -> width = 319dp
        mMenuSpec.update(319, 200, 1.0f);

        assertFalse("Scrubber should be hidden in landscape when width < 320dp",
                mMenuSpec.isScrubberVisible());
        assertTrue("Should be start-aligned in landscape when width < 320dp",
                mMenuSpec.isStartAligned());
    }

    @Test
    public void update_landscapeWidthLessThan320dp_highDensity_startAligned() {
        // Landscape (width > height), but width < 320dp.
        // width = 600px, density = 2.0f -> width = 300dp
        mMenuSpec.update(600, 400, 2.0f);

        assertFalse("Scrubber should be hidden in landscape when width < 320dp",
                mMenuSpec.isScrubberVisible());
        assertTrue("Should be start-aligned in landscape when width < 320dp",
                mMenuSpec.isStartAligned());
    }

    @Test
    public void update_landscapeWidthAtLeast320dp_scrubberVisible_notStartAligned() {
        // Landscape (width > height), width >= 320dp.
        // width = 320px, density = 1.0f -> width = 320dp
        mMenuSpec.update(320, 200, 1.0f);

        assertTrue("Scrubber should be visible in landscape when width >= 320dp",
                mMenuSpec.isScrubberVisible());
        assertFalse("Should not be start-aligned in landscape when width >= 320dp",
                mMenuSpec.isStartAligned());
    }

    @Test
    public void update_landscapeWidthAtLeast320dp_highDensity_scrubberVisible() {
        // Landscape (width > height), width >= 320dp.
        // width = 640px, density = 2.0f -> width = 320dp
        mMenuSpec.update(640, 400, 2.0f);

        assertTrue("Scrubber should be visible in landscape when width >= 320dp",
                mMenuSpec.isScrubberVisible());
        assertFalse("Should not be start-aligned in landscape when width >= 320dp",
                mMenuSpec.isStartAligned());
    }
}
