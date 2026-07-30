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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.Log;
import android.util.MemoryIntArray;
import android.system.SystemCleaner;
import java.io.IOException;
import java.lang.ref.Cleaner;
import java.util.concurrent.ConcurrentHashMap;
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
 *   <li><b>TOCTOU in {@code putIfUnchanged}:</b> Between checking the live generation and executing
 *       the atomic write, the tracker's generation could advance. If this happens, a slightly stale
 *       value gets written into the cache with the old expected generation. This is benign because
 *       the next read will immediately detect a generation mismatch and trigger a {@code
 *       SOFT_MISS}, correcting the cache.
 *   <li><b>Interleaving Trackers:</b> If two threads experience concurrent hard misses for the same
 *       key, they will both execute IPC calls and both call {@code registerTracker} followed by
 *       {@code put}. If Thread A registers Tracker A, Thread B registers Tracker B (destroying A)
 *       and puts Value B (Gen B), and then Thread A puts Value A (Gen A), the cache will hold
 *       Tracker B but the entry will hold Gen A. This mismatch will cause the next read to result
 *       in an unnecessary {@code SOFT_MISS}, which will safely trigger a refetch and correct the
 *       cache. This is an acceptable trade-off for remaining lock-free.
 * </ul>
 *
 * <p>Architectural Note: {@link ConcurrentHashMap} explicitly forbids {@code null} keys and values.
 * This cache wraps values in {@link CacheEntry} to safely allow caching system settings that are
 * deliberately unset ({@code null}).
 *
 * @param <K> The key type.
 * @param <V> The value type.
 * @hide
 */
@RavenwoodKeepWholeClass
class GenerationCache<K, V> {
  private static final String TAG = "GenerationCache";
  private static final boolean DEBUG = false;

  private static final Cleaner sCleaner = SystemCleaner.cleaner();

  static final class CacheEntry<V> {
    @Nullable final V value;
    final int generation;

    CacheEntry(@Nullable V value, int generation) {
      this.value = value;
      this.generation = generation;
    }
  }

  private final ConcurrentHashMap<K, CacheEntry<V>> mValues = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<K, GenerationTracker<K>> mTrackers = new ConcurrentHashMap<>();
  private final Consumer<K> mErrorHandler;

  GenerationCache(@NonNull Consumer<K> errorHandler) {
    mErrorHandler = errorHandler;
  }

  /**
   * Reads the live generation of the tracker for the key. Returns -1 if no tracker exists or if
   * the underlying MemoryIntArray is closed/errored.
   */
  int readLiveGeneration(@NonNull K key) {
    GenerationTracker<K> tracker = mTrackers.get(key);
    return tracker != null ? tracker.readCurrentGeneration() : -1;
  }

  /** Returns the cached entry for the key, if any. */
  @Nullable
  CacheEntry<V> getCacheEntry(@NonNull K key) {
    return mValues.get(key);
  }

  /**
   * Registers a new generation tracker for the key. Automatically destroys and replaces any
   * pre-existing tracker.
   *
   * <p>See "Interleaving Trackers" in class Javadoc for details on concurrent registration race
   * conditions.
   */
  void registerTracker(@NonNull K key, @NonNull MemoryIntArray array, int index) {
    GenerationTracker<K> newTracker =
        new GenerationTracker<>(
            key,
            array,
            index,
            (k, tracker) -> {
              destroyTracker(k, tracker);
              mErrorHandler.accept(k);
            });

    // Use putIfAbsent to avoid replacing a valid tracker that was concurrently
    // registered by another thread. If a tracker is already registered, we keep
    // the existing one and destroy the newly created one to prevent leaks.
    GenerationTracker<K> oldTracker = mTrackers.putIfAbsent(key, newTracker);
    if (oldTracker != null) {
      newTracker.destroy();
    }
  }

  /**
   * Unconditionally puts a value in the cache with the given generation. Useful when we just
   * registered a new tracker and want to populate the cache.
   */
  void put(@NonNull K key, @Nullable V value, int generation) {
    mValues.put(key, new CacheEntry<>(value, generation));
  }

  /**
   * Atomically puts a value in the cache if the live generation matches expectedGen. Prevents stale
   * writes.
   *
   * <p>See "TOCTOU in {@code putIfUnchanged}" in class Javadoc for details on benign stale-write
   * race conditions.
   */
  boolean putIfUnchanged(@NonNull K key, @Nullable V value, int expectedGen) {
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
  void invalidate(@NonNull K key) {
    mValues.remove(key);
  }

  /** Destroys the tracker for the key if it matches the active tracker. */
  void destroyTracker(@NonNull K key, @NonNull GenerationTracker<K> tracker) {
    if (mTrackers.remove(key, tracker)) {
      tracker.destroy();
      mValues.remove(key);
    }
  }

  /** Destroys the tracker for the key unconditionally. */
  void destroyTracker(@NonNull K key) {
    GenerationTracker<K> tracker = mTrackers.remove(key);
    if (tracker != null) {
      tracker.destroy();
      mValues.remove(key);
    }
  }

  /** Clears all cached values and destroys all trackers. */
  void clear() {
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
      @NonNull private final MemoryIntArray mArray;
      private final int mIndex;
      private volatile boolean mDestroyed = false;

      TrackerState(@NonNull MemoryIntArray array, int index) {
        mArray = array;
        mIndex = index;
      }

      int readGeneration(String tag, K key, Consumer<K> errorHandler) {
        if (mDestroyed || mArray.isClosed()) {
          return -1;
        }
        try {
          return mArray.get(mIndex);
        } catch (IOException | IllegalStateException e) {
          Log.e(tag, "Error getting current generation", e);
          errorHandler.accept(key);
        }
        return -1;
      }

      @Override
      public void run() {
        if (mDestroyed) {
          return;
        }
        mDestroyed = true;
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
      return mState.readGeneration(TAG, mKey, (k) -> mErrorHandler.accept(k, this));
    }

    void destroy() {
      mCleanable.clean();
    }
  }
}
