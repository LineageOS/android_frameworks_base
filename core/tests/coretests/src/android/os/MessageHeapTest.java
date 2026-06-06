/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License athasEqualMessages
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.os;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.os.Message;
import android.os.MessageHeap;

import android.util.Log;

import androidx.test.runner.AndroidJUnit4;

import java.util.concurrent.atomic.AtomicLong;
import java.util.Random;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class MessageHeapTest {
    private static final String TAG = "MessageHeapTest";

    private final AtomicLong mNextInsertSeq = new AtomicLong(1);
    private final AtomicLong mNextFrontInsertSeq = new AtomicLong(-1);

    private final Random mRand = new Random(8675309);

    private void insertMessage(MessageHeap heap, long when) {
        long seq = when != 0 ? mNextInsertSeq.incrementAndGet()
                : mNextFrontInsertSeq.decrementAndGet();

        Message m = new Message();
        m.when = when;
        m.insertSeq = seq;
        heap.add(m);
    }

    private static boolean popAndVerifyUntilEmpty(MessageHeap heap) {
        Message last = null;
        Message m;

        while (!heap.isEmpty()) {
            m = heap.poll();
            if (last != null && m.when < last.when) {
                Log.e(TAG, "popAndVerifyUntilEmpty: heap property broken last: " + last.when
                        + " popped: " + m.when);
                return false;
            }
            last = m;
        }
        return true;
    }

    private static boolean verify(MessageHeap heap) {
        if (!heap.verify()) {
            return false;
        }

        if (!popAndVerifyUntilEmpty(heap)) {
            return false;
        }
        return true;
    }

    private long getPositiveRandLong() {
        try {
            return Math.absExact(mRand.nextLong());
        } catch (ArithmeticException e) {
            return 0;
        }
    }

    private MessageHeap fillWithRandomValues(int numValues) {
        MessageHeap heap = new MessageHeap();
        for (int i = 0; i < numValues; i++) {
            insertMessage(heap, getPositiveRandLong());
        }
        return heap;
    }

    @Test
    public void fillSequentially() {
        MessageHeap heap = new MessageHeap();
        for (int i = 0; i < 4_000; i++) {
            insertMessage(heap, i);
        }
        assertTrue(verify(heap));
    }

    @Test
    public void reverseOrderTest() {
        MessageHeap heap = new MessageHeap();
        for (int i = 99; i >= 90; i--) {
            insertMessage(heap, i);
        }
        assertTrue(verify(heap));
    }

    @Test
    public void zerosTest() {
        MessageHeap heap = new MessageHeap();
        for (int i = 0; i < 10; i++) {
            insertMessage(heap, 0);
        }
        assertTrue(verify(heap));
    }

    @Test
    public void randomValuesTest() {
        final int numValues = 4_000;
        MessageHeap heap = new MessageHeap();
        for (int i = 0; i < numValues; i++) {
            insertMessage(heap, getPositiveRandLong());
        }
        assertTrue(verify(heap));
    }

    @Test
    public void fillWithRandomValuesAndZeros() {
        final int numValues = 4_000;
        MessageHeap heap = fillWithRandomValues(numValues);
        for (int i = 0; i < numValues; i++) {
            long when = getPositiveRandLong();
            if ((when % 4) == 0) {
                when = 0;
            }
            insertMessage(heap, when);
        }
        assertTrue(verify(heap));
    }

    @Test
    public void randomRemoveTest() {
        MessageHeap heap = fillWithRandomValues(4_000);
        for (int i = 0; i < heap.size(); i++) {
            if (mRand.nextBoolean()) {
                heap.remove(i);
            }
        }
        heap.maybeShrink();
        assertTrue(verify(heap));
    }

    @Test
    public void growTest() {
        MessageHeap heap = fillWithRandomValues(4_000);
        assertTrue(verify(heap));
    }

    @Test
    public void shrinkSlightly() {
        MessageHeap heap = fillWithRandomValues(4_000);
        for (int i = 0; i < 1_000; i++) {
            heap.remove(i);
        }
        heap.maybeShrink();
        assertTrue(verify(heap));
    }

    @Test
    public void shrinkCompletely() {
        MessageHeap heap = fillWithRandomValues(4_000);
        heap.removeAll();
        assertTrue(verify(heap));
    }

    @Test
    public void removeBoundsTest() {
        MessageHeap heap = new MessageHeap();
        for (int i = 0; i < 10; i++) {
            insertMessage(heap, 0);
        }
        try {
            heap.remove(heap.size());
            heap.remove(-1);
            fail("Expected IllegalArgumentException for out of bounds test");
        } catch (IllegalArgumentException e) {

        }
        assertTrue(verify(heap));
    }

    /**
     * Verifies that adding a message with a smaller 'when' value than the current minimum
     * correctly places it at the front of the heap. This directly tests the 'siftUp' operation
     * that is invoked within the add() method.
     */
    @Test
    public void add_siftsUpSmallerElementToFront() {
        MessageHeap heap = new MessageHeap();

        // Add a few messages to populate the heap.
        insertMessage(heap, 100);
        insertMessage(heap, 200);
        insertMessage(heap, 150);

        // At this point, the message with 'when' = 100 should be at the top.
        assertEquals(100, heap.peek().when);

        // Add a new message with the smallest 'when' value.
        // This should trigger a 'siftUp' operation to move it to the root.
        insertMessage(heap, 50);

        // Verify that the new smallest message is now at the top.
        assertEquals(50, heap.peek().when);
        assertEquals(4, heap.size());

        // Verify the entire heap is still valid and ordered correctly.
        assertTrue(verify(heap));
    }

    /**
     * Verifies that the heap reduces its capacity when the number of elements
     * is significantly smaller than the current large capacity.
     */
    @Test
    public void maybeShrink_shrinksWhenCapacityIsLarge() {
        MessageHeap heap = new MessageHeap();
        final int initialCapacity = heap.capacity();

        // Grow the heap significantly
        final int numItemsToTriggerLargeGrowth = initialCapacity * 4;
        for (int i = 0; i < numItemsToTriggerLargeGrowth; i++) {
            insertMessage(heap, i);
        }
        final int largeCapacity = heap.capacity();
        assertTrue("Heap should have grown", largeCapacity > initialCapacity);

        // Remove most elements so that size is well below half of the large capacity
        final int targetSize = initialCapacity;
        while (heap.size() > targetSize) {
            heap.remove(0);
        }

        // maybeShrink should reduce the capacity
        assertTrue("Heap should shrink when capacity is much larger than size", heap.maybeShrink());
        assertTrue("Capacity should be reduced", heap.capacity() < largeCapacity);
    }

    /**
     * Verifies that the heap does not shrink if the current capacity is already
     * close to the minimum required capacity, avoiding unnecessary reallocations.
     */
    @Test
    public void maybeShrink_doesNotShrinkWhenCapacityIsCloseToSize() {
        MessageHeap heap = new MessageHeap();
        final int initialCapacity = heap.capacity();

        // Grow the heap by 1 step
        final int numItemsToTriggerGrowth = initialCapacity + 1;
        for (int i = 0; i < numItemsToTriggerGrowth; i++) {
            insertMessage(heap, i);
        }
        final int grownCapacity = heap.capacity();
        assertTrue("Heap should have grown", grownCapacity > initialCapacity);

        // Remove just one element
        heap.remove(0);

        // maybeShrink should not shrink because the capacity is still close to the size
        assertFalse("Heap should not shrink when capacity is close to size", heap.maybeShrink());
        assertEquals("Capacity should remain unchanged", grownCapacity, heap.capacity());
    }

    /**
     * Verifies that the heap shrinks when all elements are removed
     * after it had grown to a large capacity.
     */
    @Test
    public void maybeShrink_shrinksWhenEmpty() {
        MessageHeap heap = new MessageHeap();
        final int initialCapacity = heap.capacity();

        // Grow the heap significantly
        final int numItemsToTriggerLargeGrowth = initialCapacity * 4;
        for (int i = 0; i < numItemsToTriggerLargeGrowth; i++) {
            insertMessage(heap, i);
        }
        final int largeCapacity = heap.capacity();
        assertTrue("Heap should have grown", largeCapacity > initialCapacity);

        // Remove all elements using remove(), which doesn't auto-shrink
        while (!heap.isEmpty()) {
            heap.remove(0);
        }

        // maybeShrink should reduce the capacity
        assertTrue("Heap should shrink when empty after large growth", heap.maybeShrink());
        assertTrue("Capacity should be reduced", heap.capacity() < largeCapacity);
    }

    /**
     * Verifies that {@code maybeShrink} does not perform a reallocation if the calculated
     * new size is the same as the current capacity. This tests the fix that prevents
     * unnecessary array copying.
     */
    @Test
    public void testWeOnlyShrinkIfCapacityWillChange() {
        MessageHeap heap = new MessageHeap();
        // Grow the heap. Initial size is 16 (`MessageHeap.INITIAL_SIZE`).
        // Adding 17 elements will trigger a grow to 16 + 8 = 24.
        final int numItemsToAdd = MessageHeap.INITIAL_SIZE + 1;

        for (int i = 0; i < numItemsToAdd; i++) {
            insertMessage(heap, 0);
        }

        assertEquals(numItemsToAdd, heap.size());
        // In this state, maybeShrink calculates a new target size which is equal to the current
        // capacity. The code under test ensures we don't reallocate if the new size is not
        // strictly less than the current capacity.
        int capacityBeforeShrink = heap.capacity();
        assertFalse(heap.maybeShrink());
        assertEquals("Capacity should not change when not shrinking", capacityBeforeShrink,
                heap.capacity());
    }
}
