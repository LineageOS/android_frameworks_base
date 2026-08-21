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

import static android.view.gesture.GestureIntent.ACTION_PRIMARY;

import static org.junit.Assert.assertEquals;

import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Test for the {@link GestureIntent} class. */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
public final class GestureIntentTest {

    @Test
    public void getAction() {
        GestureIntent intent = new GestureIntent(ACTION_PRIMARY, 123456789L);

        assertEquals(ACTION_PRIMARY, intent.getAction());
    }

    @Test
    public void getEventTime() {
        GestureIntent intent = new GestureIntent(ACTION_PRIMARY, 123456789L);

        assertEquals(123456789L, intent.getEventTime());
    }
}
