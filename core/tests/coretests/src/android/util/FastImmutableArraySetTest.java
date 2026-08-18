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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Iterator;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class FastImmutableArraySetTest {

    @Test
    public void testSetOperations() {
        String[] items = new String[]{"alpha", "beta", "gamma"};
        FastImmutableArraySet<String> set = new FastImmutableArraySet<>(items);

        assertEquals(3, set.size());
        assertTrue(set.contains("alpha"));
        assertTrue(set.contains("beta"));
        assertTrue(set.contains("gamma"));
        assertFalse(set.contains("delta"));

        // Test iterator reuse
        Iterator<String> it1 = set.iterator();
        assertTrue(it1.hasNext());
        assertEquals("alpha", it1.next());
        assertEquals("beta", it1.next());
        assertEquals("gamma", it1.next());
        assertFalse(it1.hasNext());

        Iterator<String> it2 = set.iterator();
        assertTrue(it2.hasNext());
        assertEquals("alpha", it2.next());

        assertThrows(UnsupportedOperationException.class, it1::remove);
    }
}
