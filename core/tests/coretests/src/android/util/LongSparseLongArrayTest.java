/*
 * Copyright (C) 2007 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertEquals;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;

/**
 * Tests for {@link LongSparseLongArray}.
 */
@LargeTest
@RunWith(AndroidJUnit4.class)
public class LongSparseLongArrayTest {
    private static final String TAG = "LongSparseLongArrayTest";

    @Test
    public void testSimplePut() throws Exception {
        final LongSparseLongArray array = new LongSparseLongArray(5);
        for (int i = 0; i < 48; i++) {
            final long value = 1 << i;
            array.put(value, value);
        }
        for (int i = 0; i < 48; i++) {
            final long value = 1 << i;
            assertEquals(value, array.get(value, -1));
            assertEquals(-1, array.get(-value, -1));
        }
    }

    @Test
    public void testSimplePutBackwards() throws Exception {
        final LongSparseLongArray array = new LongSparseLongArray(5);
        for (int i = 47; i >= 0; i--) {
            final long value = 1 << i;
            array.put(value, value);
        }
        for (int i = 0; i < 48; i++) {
            final long value = 1 << i;
            assertEquals(value, array.get(value, -1));
            assertEquals(-1, array.get(-value, -1));
        }
    }

    @Test
    public void testMiddleInsert() throws Exception {
        final LongSparseLongArray array = new LongSparseLongArray(5);
        for (int i = 0; i < 48; i++) {
            final long value = 1 << i;
            array.put(value, value);
        }
        final long special = (1 << 24) + 5;
        array.put(special, 1024);
        for (int i = 0; i < 48; i++) {
            final long value = 1 << i;
            assertEquals(value, array.get(value, -1));
            assertEquals(-1, array.get(-value, -1));
        }
        assertEquals(1024, array.get(special, -1));
    }

    @Test
    public void testFuzz() throws Exception {
        final Random r = new Random();

        final HashMap<Long, Long> map = new HashMap<Long, Long>();
        final LongSparseLongArray array = new LongSparseLongArray(r.nextInt(128));

        for (int i = 0; i < 10240; i++) {
            if (r.nextBoolean()) {
                final long key = r.nextLong();
                final long value = r.nextLong();
                map.put(key, value);
                array.put(key, value);
            }
            if (r.nextBoolean() && map.size() > 0) {
                final int index = r.nextInt(map.size());
                final long key = getKeyAtIndex(map, index);
                map.remove(key);
                array.delete(key);
            }
        }

        Log.d(TAG, "verifying a map with " + map.size() + " entries");

        for (Map.Entry<Long, Long> e : map.entrySet()) {
            final long key = e.getKey();
            final long value = e.getValue();
            assertEquals(value, array.get(key));
        }
    }

    @Test
    public void testCompute() {
        LongSparseLongArray sparseArray = new LongSparseLongArray();

        // Test case 1: Key does not exist.
        // It should insert the new key-value pair and return the new value.
        long value1 = sparseArray.compute(1L, (key, oldValue) -> {
            assertThat(oldValue).isEqualTo(0L);
            assertThat(key).isEqualTo(1L);
            return 10L;
        });
        assertThat(value1).isEqualTo(10L);
        assertThat(sparseArray.size()).isEqualTo(1);
        assertThat(sparseArray.get(1L)).isEqualTo(10L);

        // Test case 2: Key exists.
        // It should update the existing value and return the new value.
        long value2 = sparseArray.compute(1L, (key, oldValue) -> {
            assertThat(oldValue).isEqualTo(10L);
            assertThat(key).isEqualTo(1L);
            return 20L;
        });
        assertThat(value2).isEqualTo(20L);
        assertThat(sparseArray.size()).isEqualTo(1);
        assertThat(sparseArray.get(1L)).isEqualTo(20L);

        // Test case 3: Key was deleted, behaves like it does not exist (oldValue is 0L).
        sparseArray.put(2L, 30L);
        sparseArray.put(3L, 40L);
        assertThat(sparseArray.size()).isEqualTo(3);
        sparseArray.delete(2L);
        assertThat(sparseArray.size()).isEqualTo(2);

        long value3 = sparseArray.compute(2L, (key, oldValue) -> {
            assertThat(oldValue).isEqualTo(0L);
            assertThat(key).isEqualTo(2L);
            return 50L;
        });
        assertThat(value3).isEqualTo(50L);
        assertThat(sparseArray.size()).isEqualTo(3);
        assertThat(sparseArray.get(2L)).isEqualTo(50L);
    }

    private static <E> E getKeyAtIndex(Map<E, ?> map, int index) {
        final Iterator<E> keys = map.keySet().iterator();
        for (int i = 0; i < index; i++) {
            keys.next();
        }
        return keys.next();
    }
}
