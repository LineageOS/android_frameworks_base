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

package android.tracing.changelogging;

import android.annotation.Hide;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lock-free flat hash set with open addressing and linear probing used by the ChangeLogging
 * tool to record identity hashes of mutated (dirty) tracked objects.
 *
 * <p>Ideally, this container's operations are executed sequentially, e.g. while holding the
 * WindowManager global lock. Nevertheless, to be on the safe side, the data structure provides
 * basic thread-safety in case:
 * <ul>
 *   <li>Any tracked field is concurrently mutated by a binder thread.
 *   <li>Any instrumented code in framework.jar is concurrently executed by other services in
 *       system_server.
 * </ul>
 * <p>Under concurrent access, this container does not guarantee strict data consistency (e.g. a
 * hash insertion might occasionally be dropped during concurrent capacity expansion), but it is
 * guaranteed to be crash-safe (no infinite loops, null pointer exceptions, out-of-bounds errors).
 *
 * <p>Note: The sentinel value for an empty slot is 0, which is guaranteed not to clash with the
 * identityHashCode of valid (non-null) objects. See Object::GenerateIdentityHashCode()
 * implementation.
 */
@Hide
@android.ravenwood.annotation.RavenwoodKeepWholeClass
public final class DirtySet {
    public static final int INITIAL_CAPACITY = (1 << 10); // Must be a power of 2 for fast modulo
                                                          // operations
    private static final int EMPTY_SLOT = 0;
    private static final VarHandle TABLE_HANDLE = MethodHandles.arrayElementVarHandle(int[].class);

    private static final AtomicInteger sSize = new AtomicInteger(0);
    private static volatile int[] sTable = null;

    /**
     * Adds a dirty object (identity hash code) to the set if it is not already present.
     * If the set is full, the insertion doesn't happen, but the dirty object won't be missed
     * as and contains() will always return true.
     *
     * @param hash the identity hash code of the dirty object.
     */
    public static void add(int hash) {
        if (hash == 0) {
            throw new IllegalArgumentException(
                    "Identity hash code of a valid object (not a null reference) cannot be 0");
        }

        int[] table = sTable;

        if (table == null || isFull(table)) {
            return;
        }

        int moduloMask = table.length - 1;
        int startIndex = (hash ^ (hash >>> 16)) & moduloMask; // Bitwise mixing to reduce clustering
        int index = startIndex;

        while (true) {
            int current = (int) TABLE_HANDLE.getVolatile(table, index);

            if (current == hash) {
                return;
            }

            if (current == EMPTY_SLOT) {
                // Try (CAS) to write into the empty slot
                if (TABLE_HANDLE.compareAndSet(table, index, EMPTY_SLOT, hash)) {
                    sSize.incrementAndGet();
                    return;
                }

                // CAS failed, another writer stole the slot. Check again the current slot in case
                // the other writer wrote the same hash like "ours".
                continue;
            }

            index = (index + 1) & moduloMask;

            if (index == startIndex) {
                break;
            }
        }
    }

    /**
     * Checks if the given object (identity hash code) is present in the set.
     * If the set is considered full, this method will always return true to be on the safe side
     * and avoid missing dirty objects.
     *
     * @param hash the identity hash code of the object to check.
     * @return true if the hash is in the set or if the set is full, false otherwise.
     */
    public static boolean contains(int hash) {
        int[] table = sTable;

        if (table == null) {
            return false;
        }

        if (isFull(table)) {
            return true;
        }

        int moduloMask = table.length - 1;
        int startIndex = (hash ^ (hash >>> 16)) & moduloMask; // Bitwise mixing to reduce clustering
        int index = startIndex;

        while (true) {
            int current = (int) TABLE_HANDLE.getVolatile(table, index);

            if (current == hash) {
                return true;
            }
            if (current == EMPTY_SLOT) {
                return false;
            }

            index = (index + 1) & moduloMask;

            if (index == startIndex) {
                break;
            }
        }

        return false;
    }

    /**
     * Clears all elements from the set. If the set was full, it expands the capacity by a factor 2
     * to better accommodate insertions during the next cycle. This operation is performed at the
     * end of each incremental tracing cycle (during the change collection/logging phase), so that
     * if the set happens to be underdimensioned it will reach a suitable size after a few cycles.
     */
    public static void clearAndExpandCapacityIfNeeded() {
        int[] table = sTable;
        if (table == null) {
            return;
        }
        if (isFull(table)) {
            int newCapacity = table.length << 1; // Double the capacity
            table = new int[newCapacity];
        } else {
            Arrays.fill(table, EMPTY_SLOT);
        }
        sTable = table;
        sSize.set(0);
    }

    /**
     * @return the number of tracked elements in the set.
     */
    public static int size() {
        return sSize.get();
    }

    /**
     * @return the current maximum capacity of the set. 0 if disabled.
     */
    public static int capacity() {
        int[] table = sTable;
        if (table == null) {
            return 0;
        }
        return table.length;
    }

    /**
     * Enables tracking by allocating the internal hash table.
     */
    public static void enable() {
        sTable = new int[INITIAL_CAPACITY];
        sSize.set(0);
    }

    /**
     * Disables tracking by de-allocating the internal hash table. Subsequent add() calls become a
     * noop.
     */
    public static void disable() {
        sTable = null;
        sSize.set(0);
    }

    private static boolean isFull(int[] table) {
        // Consider it full when load factor >= 0.5, i.e. when the linear probing performance starts
        // degrading.
        return sSize.get() >= (table.length >> 1);
    }
}
