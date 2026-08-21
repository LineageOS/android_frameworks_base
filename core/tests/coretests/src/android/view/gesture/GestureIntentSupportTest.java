/*
 * Copyright 2026 The Android Open Source Project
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

package android.view.gesture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Test for the {@link GestureIntentSupport} class. */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
public final class GestureIntentSupportTest {

    private static final int DISPLAY_PRIMARY = 0;
    private static final int DISPLAY_SECONDARY = 1;

    private static final int ACTION_1 = 1;
    private static final int ACTION_2 = 2;
    private static final int ACTION_3 = 3;

    @Test
    public void builder_addActions() {
        GestureIntentSupport support =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(DISPLAY_PRIMARY, (1 << ACTION_1) | (1 << ACTION_2))
                        .addSupportedActions(DISPLAY_SECONDARY, (1 << ACTION_3))
                        .build();

        assertTrue(support.isActionSupported(DISPLAY_PRIMARY, ACTION_1));
        assertTrue(support.isActionSupported(DISPLAY_PRIMARY, ACTION_2));
        assertFalse(support.isActionSupported(DISPLAY_PRIMARY, ACTION_3));

        assertFalse(support.isActionSupported(DISPLAY_SECONDARY, ACTION_1));
        assertFalse(support.isActionSupported(DISPLAY_SECONDARY, ACTION_2));
        assertTrue(support.isActionSupported(DISPLAY_SECONDARY, ACTION_3));

        assertEquals(
                (1 << ACTION_1) | (1 << ACTION_2),
                support.getSupportedActionsBitSet(DISPLAY_PRIMARY));
        assertEquals((1 << ACTION_3), support.getSupportedActionsBitSet(DISPLAY_SECONDARY));
    }

    @Test
    public void builder_merge() {
        GestureIntentSupport support1 =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(DISPLAY_PRIMARY, 1 << ACTION_1)
                        .build();

        GestureIntentSupport support2 =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(DISPLAY_PRIMARY, 1 << ACTION_2)
                        .addSupportedActions(DISPLAY_SECONDARY, 1 << ACTION_3)
                        .build();

        GestureIntentSupport merged =
                new GestureIntentSupport.Builder().merge(support1).merge(support2).build();

        assertTrue(merged.isActionSupported(DISPLAY_PRIMARY, ACTION_1));
        assertTrue(merged.isActionSupported(DISPLAY_PRIMARY, ACTION_2));
        assertTrue(merged.isActionSupported(DISPLAY_SECONDARY, ACTION_3));

        assertEquals(
                (1 << ACTION_1) | (1 << ACTION_2),
                merged.getSupportedActionsBitSet(DISPLAY_PRIMARY));
    }
}
