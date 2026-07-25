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

package android.content.res;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import android.platform.test.annotations.Presubmit;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import org.junit.Test;
import org.junit.runner.RunWith;

@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ThemeKeyTest {

    private Resources.ThemeKey newThemeKey() {
        return new Resources.ThemeKey();
    }

    private void append(Resources.ThemeKey key, int resId, boolean force) {
        key.append(resId, force);
    }

    private Resources.ThemeKey clone(Resources.ThemeKey key) {
        return key.clone();
    }

    private int getCount(Resources.ThemeKey key) {
        return key.mCount;
    }

    private int[] getResId(Resources.ThemeKey key) {
        return key.mResId;
    }

    @Test
    public void testThemeKeyHashCodeAfterMoveToLast() {
        Resources.ThemeKey key1 = newThemeKey();
        append(key1, 1, false);
        append(key1, 2, false);
        append(key1, 1, false); // Triggers moveToLast

        Resources.ThemeKey key2 = newThemeKey();
        append(key2, 2, false);
        append(key2, 1, false);

        // They should have the same array content [2, 1]
        assertEquals(getCount(key1), getCount(key2));
        assertEquals(getResId(key1)[0], getResId(key2)[0]);
        assertEquals(getResId(key1)[1], getResId(key2)[1]);

        // They should be equal and have same hash code
        assertEquals(key1, key2);
        assertEquals(key1.hashCode(), key2.hashCode());
    }

    @Test
    public void testThemeKeyCloneIsDeepCopy() {
        Resources.ThemeKey key1 = newThemeKey();
        append(key1, 1, false);
        append(key1, 2, false);

        Resources.ThemeKey key2 = clone(key1);
        assertEquals(key1, key2);

        // Mutate key1, key2 should not change if it was deep copy
        append(key1, 3, false);
        assertNotEquals(key1, key2);

        // Check that key2 arrays were not modified
        assertEquals(2, getCount(key2));
        assertEquals(1, getResId(key2)[0]);
        assertEquals(2, getResId(key2)[1]);
    }
}
