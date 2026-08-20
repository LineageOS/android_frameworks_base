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

package android.view.contentcapture;

import static com.google.common.truth.Truth.assertThat;

import android.view.autofill.AutofillId;

import androidx.test.filters.SmallTest;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.HashMap;
import java.util.Random;

/**
 * Unit test for {@link AutofillIdOffsetMap}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(JUnit4.class)
@SmallTest
public class AutofillIdOffsetMapTest {

    @Test
    public void testBasicPutAndGet() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2); // capacity 4
        AutofillId id1 = new AutofillId(1);
        AutofillId id2 = new AutofillId(2);

        map.put(id1, 10);
        map.put(id2, 20);

        assertThat(map.get(id1)).isEqualTo(10);
        assertThat(map.get(id2)).isEqualTo(20);
    }

    @Test
    public void testOverwrite() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2);
        AutofillId id1 = new AutofillId(1);

        map.put(id1, 10);
        assertThat(map.get(id1)).isEqualTo(10);

        map.put(id1, 20);
        assertThat(map.get(id1)).isEqualTo(20);
    }

    @Test
    public void testGetNonExistent() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2);
        AutofillId id1 = new AutofillId(1);

        assertThat(map.get(id1)).isEqualTo(-1);
    }

    @Test
    public void testRemove() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2);
        AutofillId id1 = new AutofillId(1);

        map.put(id1, 10);
        assertThat(map.get(id1)).isEqualTo(10);

        map.remove(id1);
        assertThat(map.get(id1)).isEqualTo(-1);
    }

    @Test
    public void testSlotReclamation() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2); // capacity 4
        AutofillId id1 = new AutofillId(1);
        AutofillId id2 = new AutofillId(2);

        map.put(id1, 10);
        map.put(id2, 20);

        map.remove(id1); // id1 slot becomes null or filled

        // Put new key
        AutofillId id3 = new AutofillId(3);
        map.put(id3, 30);

        assertThat(map.get(id3)).isEqualTo(30);
        assertThat(map.get(id1)).isEqualTo(-1);
        assertThat(map.get(id2)).isEqualTo(20);
    }

    @Test
    public void testResize() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(1); // capacity 2
        AutofillId id1 = new AutofillId(1);
        AutofillId id2 = new AutofillId(2);

        map.put(id1, 10);
        // Threshold is 50% load factor. 50% of 2 is 1.
        // Inserting id2 (occupied becomes 2 > 1) triggers resize to 4.
        map.put(id2, 20);

        assertThat(map.get(id1)).isEqualTo(10);
        assertThat(map.get(id2)).isEqualTo(20);
        assertThat(map.mCapacity).isEqualTo(4);
    }

    @Test
    public void testClear() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2);
        AutofillId id1 = new AutofillId(1);
        AutofillId id2 = new AutofillId(2);

        map.put(id1, 10);
        map.put(id2, 20);

        map.clear();

        assertThat(map.get(id1)).isEqualTo(-1);
        assertThat(map.get(id2)).isEqualTo(-1);
        assertThat(map.mOccupied).isEqualTo(0);
    }

    @Test
    public void testLargeNumberOfEntries() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(8); // initial capacity 16
        int numEntries = 500;

        for (int i = 0; i < numEntries; i++) {
            map.put(new AutofillId(i), i * 10);
        }

        for (int i = 0; i < numEntries; i++) {
            assertThat(map.get(new AutofillId(i))).isEqualTo(i * 10);
        }
    }

    @Test
    public void testNegativeValueHandling() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2);
        AutofillId id = new AutofillId(1);
        Assert.assertThrows(IllegalArgumentException.class, () -> map.put(id, -1));
    }

    @Test
    public void testConstructorOverflow() {
        Assert.assertThrows(IllegalArgumentException.class,
                () -> new AutofillIdOffsetMap((1 << 29) + 1));
    }

    @Test
    public void testSentinelValueConflict() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2);
        AutofillId sentinelId = new AutofillId(-1);

        map.put(sentinelId, 10);
        assertThat(map.get(sentinelId)).isEqualTo(10);

        map.remove(sentinelId);
        assertThat(map.get(sentinelId)).isEqualTo(-1);
    }

    @Test
    public void testDoubleRemoval() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2);
        AutofillId id1 = new AutofillId(1);

        map.put(id1, 10);
        map.remove(id1);
        assertThat(map.get(id1)).isEqualTo(-1);

        // Remove again
        map.remove(id1);
        assertThat(map.get(id1)).isEqualTo(-1);
    }

    @Test
    public void testAutofillIdEquality() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2);
        AutofillId id1 = new AutofillId(1);
        AutofillId id2 = new AutofillId(1); // Different instance, same ID

        map.put(id1, 10);
        assertThat(map.get(id2)).isEqualTo(10);

        map.remove(id2);
        assertThat(map.get(id1)).isEqualTo(-1);
    }

    @Test
    public void testSlotReclamationVerification() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2); // capacity 4
        AutofillId id1 = new AutofillId(1); // Hashes to 1
        AutofillId id2 = new AutofillId(2); // Hashes to 0

        map.put(id1, 10);
        map.put(id2, 20);
        assertThat(map.mOccupied).isEqualTo(2);

        // Remove id1, slot 1 becomes null, slot 0 remains id2
        map.remove(id1);
        assertThat(map.mOccupied).isEqualTo(1);
        assertThat(map.mKeys[1]).isNull();
        assertThat(map.mKeys[0]).isEqualTo(id2);

        // Put new key that hashes to 1, should reclaim slot 1
        AutofillId id3 = new AutofillId(9); // Hashes to 1
        map.put(id3, 30);

        assertThat(map.get(id3)).isEqualTo(30);
        assertThat(map.mOccupied).isEqualTo(2);
        assertThat(map.mKeys[1]).isEqualTo(id3);
    }

    @Test
    public void testWraparoundShiftDeletion() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(2); // capacity 4
        AutofillId id1 = new AutofillId(4); // Hashes to 3
        AutofillId id2 = new AutofillId(12); // Hashes to 3 (collides, wraps to 0)

        map.put(id1, 10);
        map.put(id2, 20);

        assertThat(map.mCapacity).isEqualTo(4);
        assertThat(map.mOccupied).isEqualTo(2);
        assertThat(map.mKeys[3]).isEqualTo(id1);
        assertThat(map.mKeys[0]).isEqualTo(id2);

        // Remove id1 at index 3. id2 at index 0 should shift backward to index 3.
        map.remove(id1);

        assertThat(map.mOccupied).isEqualTo(1);
        assertThat(map.get(id1)).isEqualTo(-1);
        assertThat(map.get(id2)).isEqualTo(20);

        assertThat(map.mKeys[3]).isEqualTo(id2); // id2 shifted to index 3
        assertThat(map.mKeys[0]).isNull();        // index 0 became null
    }

    @Test
    public void testHighChurnFuzzTest() {
        AutofillIdOffsetMap map = new AutofillIdOffsetMap(16); // Capacity 32
        HashMap<AutofillId, Integer> shadow = new HashMap<>();
        Random random = new Random(42);

        int numOperations = 10000;
        for (int i = 0; i < numOperations; i++) {
            int op = random.nextInt(3);
            AutofillId id = new AutofillId(random.nextInt(100)); // Churn over 100 unique IDs

            if (op == 0 || op == 1) { // Put (66% chance)
                int val = random.nextInt(1000);
                map.put(id, val);
                shadow.put(id, val);
            } else { // Remove (33% chance)
                map.remove(id);
                shadow.remove(id);
            }

            // Assert state consistency after every operation
            assertThat(map.mOccupied).isEqualTo(shadow.size());
            for (AutofillId key : shadow.keySet()) {
                assertThat(map.get(key)).isEqualTo(shadow.get(key));
            }
        }
    }
}
