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

package android.view.animation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link TranslateXAnimation}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TranslateXAnimationTest {

    @Test
    public void testConstructor_floats() {
        // Verify constructor taking horizontal delta floats.
        TranslateXAnimation anim = new TranslateXAnimation(0.0f, 100.0f);
        assertNotNull(anim);
        assertEquals(0L, anim.getDuration());
        assertEquals(0L, anim.getStartOffset());
    }

    @Test
    public void testConstructor_typesAndValues() {
        // Verify constructor taking horizontal delta types and values.
        TranslateXAnimation anim =
                new TranslateXAnimation(
                        Animation.ABSOLUTE, 0.0f,
                        Animation.ABSOLUTE, 50.0f);
        assertNotNull(anim);
        assertEquals(0L, anim.getDuration());
        assertEquals(0L, anim.getStartOffset());
    }
}
