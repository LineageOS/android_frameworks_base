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

package android.provider;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.Log;
import android.util.MemoryIntArray;
import android.system.SystemCleaner;
import java.io.IOException;
import java.lang.ref.Cleaner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * A thread-safe, generic cache that uses {@link MemoryIntArray} generation trackers to validate
 * cached values.
 *
 * <p>Concurrency Rules:
 * <ul>
 *   <li><b>Lock-Free Pure Reads:</b> Reads are side-effect-free and do not mutate internal tracker
 *       state.
 *   <li><b>Stale Write Prevention:</b> Out-of-band IPC fetches are only cached if the live
 *       generation matches expectedGen.
 *   <li><b>Linearizability:</b> Map updates use atomic {@link ConcurrentHashMap} operations.
 *   <li><b>Resource Safety:</b> Replaced or evicted trackers are destroyed without throwing
 *       exceptions or leaking File Descriptors.
 * </ul>
 *
 * <p>Concurrency & Race Conditions (Benign Edge Cases):
 *
 * <ul>
 *   <li><b>TOCTOU in {@code putIfUnchanged}:</b> Between checking the live
 *       generation and executing the atomic write, the tracker's generation
 *       could advance. If this happens, a slightly stale value gets written
 *       into the cache with the old expected generation. This is benign
 *       because the next read will immediately detect a generation mismatch
 *       and trigger a {@code SOFT_MISS}, correcting the cache.
 *   <li><b>Interleaving Trackers:</b> If two threads experience concurrent
 *       hard misses for the same key, they will both execute IPC calls and
 *       both call {@code registerTracker} followed by {@code put}. If Thread A
 *       registers Tracker A, Thread B attempts to register Tracker B (which is
 *       immediately destroyed because Tracker A is kept due to first-wins
 *       logic) and puts Value B (Gen B), and then Thread A puts Value A (Gen A),
 *       the cache will hold Tracker A but the entry will hold Gen A (while
 *       the live generation in Tracker A is Gen B). This mismatch will cause
 *       the next read to result in an unnecessary {@code SOFT_MISS}, which
 *       will safely trigger a refetch and correct the cache. This is an
 *       acceptable trade-off for remaining lock-free.
 * </ul>
 *
 * <p>Architectural Note: {@link ConcurrentHashMap} explicitly forbids
 * {@code null} keys and values. This cache wraps values in {@link CacheEntry}
 * to safely allow caching system settings that are deliberately unset
 * ({@code null}).
 *
 * @param <K> The key type.
 * @param <V> The value type.
 */
@RavenwoodKeepWholeClass
@Hide
public class GenerationCache<K, V> {
  private static final String TAG = "GenerationCache";
  private static final boolean DEBUG = false;

  private static final Cleaner sCleaner = SystemCleaner.cleaner();

  @Hide
  public static final class CacheEntry<V> {
    @Hide @Nullable public final V value;
    @Hide public final int generation;

    @Hide
    public CacheEntry(@Nullable V value, int generation) {
      this.value = value;
      this.generation = generation;
    }
  }

  private final ConcurrentHashMap<K, CacheEntry<V>> mValues = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<K, GenerationTracker<K>> mTrackers = new ConcurrentHashMap<>();
  private final Consumer<K> mErrorHandler;

  @Hide
  public GenerationCache(@NonNull Consumer<K> errorHandler) {
    mErrorHandler = errorHandler;
  }

  /**
   * Reads the live generation of the tracker for the key. Returns -1 if no tracker exists or if
   * the underlying MemoryIntArray is closed/errored.
   */
  @Hide
  public int readLiveGeneration(@NonNull K key) {
    GenerationTracker<K> tracker = mTrackers.get(key);
    return tracker != null ? tracker.readCurrentGeneration() : -1;
  }

  /** Returns the cached entry for the key, if any. */
  @Hide
  @Nullable
  public CacheEntry<V> getCacheEntry(@NonNull K key) {
    return mValues.get(key);
  }

  /**
   * Registers a new generation tracker for the key. If a tracker is already registered,
   * the pre-existing one is kept and the newly created one is destroyed, unless the
   * pre-existing one is closed.
   *
   * <p>See "Interleaving Trackers" in class Javadoc for details on concurrent registration race
   * conditions.
   */
  @Hide
  public void registerTracker(@NonNull K key, @NonNull MemoryIntArray array, int index) {
    GenerationTracker<K> newTracker =
        new GenerationTracker<>(
            key,
            array,
            index,
            (k, tracker) -> {
              destroyTracker(k, tracker);
              mErrorHandler.accept(k);
            });

    while (true) {
      GenerationTracker<K> oldTracker = mTrackers.get(key);

      // If there is an existing tracker and it is still valid, we keep it and
      // discard the new one to prevent leaks.
      if (oldTracker != null && oldTracker.readCurrentGeneration() >= 0) {
        newTracker.destroy();
        break;
      }

      // If the existing tracker is invalid (closed), we attempt to remove it.
      if (oldTracker != null) {
        if (mTrackers.remove(key, oldTracker)) {
          oldTracker.destroy();
        }
        // If removal failed, it means another thread concurrently modified it.
        // Retry to check the new state.
        continue;
      }

      // Try to register the new tracker.
      oldTracker = mTrackers.putIfAbsent(key, newTracker);
      if (oldTracker == null) {
        break;
      }
      // If registration failed, another thread registered one concurrently.
      // Retry to check if the new one is valid.
    }
  }

  /**
   * Unconditionally puts a value in the cache with the given generation. Useful when we just
   * registered a new tracker and want to populate the cache.
   */
  @Hide
  public void put(@NonNull K key, @Nullable V value, int generation) {
    mValues.put(key, new CacheEntry<>(value, generation));
  }

  /**
   * Atomically puts a value in the cache if the live generation matches
   * expectedGen. Prevents stale writes.
   *
   * <p>See "TOCTOU in {@code putIfUnchanged}" in class Javadoc for details on benign stale-write
   * race conditions.
   */
  @Hide
  public boolean putIfUnchanged(@NonNull K key, @Nullable V value, int expectedGen) {
    GenerationTracker<K> tracker = mTrackers.get(key);
    if (tracker == null) {
      return false;
    }

    int liveGen = tracker.readCurrentGeneration();
    if (liveGen != expectedGen) {
      if (DEBUG) {
        Log.d(
            TAG,
            "Stale write prevented for key: "
                + key
                + ". Expected: "
                + expectedGen
                + ", Live: "
                + liveGen);
      }
      return false;
    }

    mValues.compute(
        key,
        (k, currentEntry) -> {
          if (currentEntry != null && currentEntry.generation > expectedGen) {
            return currentEntry;
          }
          return new CacheEntry<>(value, expectedGen);
        });
    return true;
  }

  /** Invalidate the cached value for the key. */
  @Hide
  public void invalidate(@NonNull K key) {
    mValues.remove(key);
  }

  /** Destroys the tracker for the key if it matches the active tracker. */
  @Hide
  public void destroyTracker(@NonNull K key, @NonNull GenerationTracker<K> tracker) {
    if (mTrackers.remove(key, tracker)) {
      tracker.destroy();
      mValues.remove(key);
    }
  }

  /** Destroys the tracker for the key unconditionally. */
  @Hide
  public void destroyTracker(@NonNull K key) {
    GenerationTracker<K> tracker = mTrackers.remove(key);
    if (tracker != null) {
      tracker.destroy();
      mValues.remove(key);
    }
  }

  /** Clears all cached values and destroys all trackers. */
  @Hide
  public void clear() {
    for (GenerationTracker<K> tracker : mTrackers.values()) {
      tracker.destroy();
    }
    mTrackers.clear();
    mValues.clear();
  }

  private static final class GenerationTracker<K> {
    @NonNull private final K mKey;
    @NonNull private final BiConsumer<K, GenerationTracker<K>> mErrorHandler;
    @NonNull private final Cleaner.Cleanable mCleanable;
    @NonNull private final TrackerState<K> mState;

    private static final class TrackerState<K> implements Runnable {
      // State representation in mState (AtomicInteger):
      // - Lower 30 bits (MASK_READER_COUNT): Active reader count.
      // - Bit 30 (FLAG_CLOSED): Array is closed (no access allowed).
      // - Bit 31 (FLAG_DESTROYED): Tracker is marked for destruction
      //   (no new reads allowed, but existing reads can complete).
      //
      // State transition flow:
      // 1. [Reader Count >= 0, CLOSED=0, DESTROYED=0] -> Active state.
      //    Readers increment/decrement count.
      // 2. [Reader Count > 0, CLOSED=0, DESTROYED=1] -> Destroyed (pending close) state
      //    (triggered by destroyTracker). No new reads allowed.
      //    Transition to 3 occurs atomically when the last active reader
      //    decrements the count to 0.
      // 3. [Reader Count = 0, CLOSED=1, DESTROYED=1] -> Closed state.
      //    Underlying MemoryIntArray is closed.
      private static final int MASK_READER_COUNT = 0x3FFFFFFF;
      private static final int FLAG_DESTROYED = 0x80000000;
      private static final int FLAG_CLOSED = 0x40000000;

      @NonNull private final MemoryIntArray mArray;
      private final int mIndex;
      @NonNull private final AtomicInteger mState = new AtomicInteger(0);

      TrackerState(@NonNull MemoryIntArray array, int index) {
        mArray = array;
        mIndex = index;
      }

      int readGeneration(K key, Consumer<K> errorHandler) {
        int stateBefore;
        int stateAfter;
        // Try to atomically acquire a read reference by incrementing the reader count.
        // We loop until CAS succeeds, or we detect that the tracker has been destroyed.
        while (true) {
          stateBefore = mState.get();
          if ((stateBefore & FLAG_DESTROYED) != 0) {
            return -1;
          }
          stateAfter = stateBefore + 1;
          if (mState.compareAndSet(stateBefore, stateAfter)) {
            break;
          }
        }


        try {
          return mArray.get(mIndex);
        } catch (IOException | IllegalStateException e) {
          Log.e(TAG, "Error getting current generation", e);
          errorHandler.accept(key);
        } finally {
          decrementAndMaybeClose();
        }
        return -1;
      }

      private void decrementAndMaybeClose() {
        int stateBefore;
        int stateAfter;
        // Try to atomically decrement the reader count.
        // If the tracker is destroyed and we are the last reader, we also transition to CLOSED
        // and trigger the array close.
        while (true) {
          stateBefore = mState.get();
          if ((stateBefore & MASK_READER_COUNT) == 0) {
            Log.wtf(TAG, "decrementAndMaybeClose called when reader count is 0! state="
                + Integer.toHexString(stateBefore));
            return;
          }
          stateAfter = stateBefore - 1;
          boolean shouldClose = false;
          if ((stateBefore & FLAG_DESTROYED) != 0 && (stateBefore & MASK_READER_COUNT) == 1) {
            if ((stateBefore & FLAG_CLOSED) == 0) {
              stateAfter |= FLAG_CLOSED;
              shouldClose = true;
            }
          }
          if (mState.compareAndSet(stateBefore, stateAfter)) {
            if (shouldClose) {
              closeArray();
            }
            break;
          }
        }
      }

      @Override
      public void run() {
        int stateBefore;
        int stateAfter;
        // Triggered by the GC Cleaner or explicit destroy.
        // Mark the tracker as DESTROYED so no new reads can start.
        // If there are no active readers, we can close the array immediately (CLOSED).
        // Otherwise, the last reader will close it when decrementing the count.
        while (true) {
          stateBefore = mState.get();
          if ((stateBefore & FLAG_DESTROYED) != 0) {
            return;
          }
          stateAfter = stateBefore | FLAG_DESTROYED;
          boolean shouldClose = false;
          if ((stateBefore & MASK_READER_COUNT) == 0) {
            stateAfter |= FLAG_CLOSED;
            shouldClose = true;
          }
          if (mState.compareAndSet(stateBefore, stateAfter)) {
            if (shouldClose) {
              closeArray();
            }
            break;
          }
        }
      }

      private void closeArray() {
        try {
          if (!Settings.isInSystemServer() && !mArray.isClosed()) {
            mArray.close();
          }
        } catch (IOException e) {
          Log.e(TAG, "Error closing the generation tracking array", e);
        }
      }
    }

    GenerationTracker(
        @NonNull K key,
        @NonNull MemoryIntArray array,
        int index,
        @NonNull BiConsumer<K, GenerationTracker<K>> errorHandler) {
      mKey = key;
      mErrorHandler = errorHandler;
      mState = new TrackerState<>(array, index);
      mCleanable = sCleaner.register(this, mState);
    }

    int readCurrentGeneration() {
      return mState.readGeneration(mKey, (k) -> mErrorHandler.accept(k, this));
    }

    void destroy() {
      mCleanable.clean();
    }
  }
}
