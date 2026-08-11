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

package com.android.server.content;

import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.app.ActivityManagerInternal;
import android.content.ContentResolver;
import android.database.IContentObserver;
import android.net.Uri;
import android.os.IBinder;
import android.os.RemoteException;
import android.text.format.DateUtils;
import android.util.ArrayMap;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.flags.Flags;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Collection of detected change notifications that should be delivered.
 * <p>
 * To help reduce Binder transaction overhead, this class clusters together
 * multiple {@link Uri} where all other arguments are identical.
 * <p>
 * <b>Note:</b> This class is <i>not</i> thread-safe. It is designed to be used
 * as a short-lived, thread-confined local helper object per notification dispatch
 * call (e.g. inside {@code ContentService.notifyChange()}). If an instance is shared
 * across threads, callers must provide external synchronization.
 */
@VisibleForTesting
public class ContentObserverCollector {
    private static final long DEFAULT_BACKGROUND_OBSERVER_DELAY = 10 * DateUtils.SECOND_IN_MILLIS;

    private static volatile long sBackgroundObserverDelay = DEFAULT_BACKGROUND_OBSERVER_DELAY;

    @GuardedBy("sPendingBatches")
    private static final Map<ObserverIdentityKey, PendingBatch> sPendingBatches =
            new HashMap<>();

    private record ObserverIdentityKey(
            IBinder observerBinder, int uid, int userId, boolean selfChange) {
        ObserverIdentityKey(IContentObserver observer, int uid, int userId, boolean selfChange) {
            this(observer.asBinder(), uid, userId, selfChange);
        }
    }

    /**
     * Represents a coalesced batch of URI change notifications pending delivery to a specific
     * background observer.
     */
    private static final class PendingBatch {
        final IContentObserver mObserver;
        final int mUserId;
        final boolean mSelfChange;
        int mFlags;
        // TODO(b/542658406): Enforce MAX_COALESCED_URIS limit per batch to prevent memory growth
        // and Binder TransactionTooLargeException.
        final Set<Uri> mUris = new LinkedHashSet<>();

        PendingBatch(IContentObserver observer, int userId,
                boolean selfChange, int flags, List<Uri> initialUris) {
            mObserver = observer;
            mUserId = userId;
            mSelfChange = selfChange;
            mFlags = flags;
            if (initialUris != null) {
                mUris.addAll(initialUris);
            }
        }
    }

    /**
     * Clears pending background notification batches for testing.
     */
    @VisibleForTesting
    public static void clearPendingForTesting() {
        synchronized (sPendingBatches) {
            sPendingBatches.clear();
        }
    }

    private final ArrayMap<Key, List<Uri>> mCollected = new ArrayMap<>();

    private static class Key {
        final IContentObserver mObserver;
        final int mUid;
        final boolean mSelfChange;
        final int mFlags;
        final int mUserId;

        Key(IContentObserver observer, int uid, boolean selfChange, int flags, int userId) {
            mObserver = observer;
            mUid = uid;
            mSelfChange = selfChange;
            mFlags = flags;
            mUserId = userId;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            final Key other = (Key) o;
            return Objects.equals(mObserver, other.mObserver)
                    && (mUid == other.mUid)
                    && (mSelfChange == other.mSelfChange)
                    && (mFlags == other.mFlags)
                    && (mUserId == other.mUserId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mObserver, mUid, mSelfChange, mFlags, mUserId);
        }
    }

    /**
     * Collects a change notification event to be dispatched.
     */
    public void collect(IContentObserver observer, int uid, boolean selfChange, Uri uri,
            int flags, int userId) {
        final Key key = new Key(observer, uid, selfChange, flags, userId);
        List<Uri> value = mCollected.get(key);
        if (value == null) {
            value = new ArrayList<>();
            mCollected.put(key, value);
        }
        value.add(uri);
    }

    /**
     * Returns the number of collected observer entries.
     */
    public int getObserverCount() {
        return mCollected.size();
    }

    /**
     * Dispatches all collected change notifications to their observers.
     */
    public void dispatch() {
        for (int i = 0; i < mCollected.size(); i++) {
            final Key key = mCollected.keyAt(i);
            final List<Uri> value = mCollected.valueAt(i);

            // Immediately dispatch notifications to foreground apps that
            // are important to the user; all other background observers are
            // delayed to avoid stampeding
            final boolean noDelay = (key.mFlags & ContentResolver.NOTIFY_NO_DELAY) != 0;
            @ProcessState final int procState = LocalServices.getService(
                            ActivityManagerInternal.class)
                    .getUidProcessState(key.mUid);
            if (procState <= ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND || noDelay) {
                dispatchImmediate(key, value);
            } else if (Flags.coalesceContentObserverNotifs()) {
                dispatchCoalescedBackground(key, value);
            } else {
                dispatchLegacyBackground(key, value);
            }
        }
    }

    /**
     * Dispatches notifications immediately on the calling thread.
     * <p>
     * Used for foreground processes and urgent notifications
     * (e.g., {@link ContentResolver#NOTIFY_NO_DELAY}) to ensure minimal latency.
     */
    private static void dispatchImmediate(Key key, List<Uri> uris) {
        invokeOnChangeEtc(key.mObserver, key.mSelfChange, uris, key.mFlags, key.mUserId);
    }

    /**
     * Dispatches background notifications with coalescing.
     * <p>
     * Accumulates pending URIs and aggregates flags for the same target observer over the
     * {@link #sBackgroundObserverDelay} window before delivering a single coalesced Binder
     * IPC callback.
     */
    private static void dispatchCoalescedBackground(Key key, List<Uri> uris) {
        final ObserverIdentityKey identityKey = new ObserverIdentityKey(
                key.mObserver, key.mUid, key.mUserId, key.mSelfChange);
        synchronized (sPendingBatches) {
            PendingBatch batch = sPendingBatches.get(identityKey);
            if (batch == null) {
                batch = new PendingBatch(key.mObserver, key.mUserId,
                        key.mSelfChange, key.mFlags, uris);
                sPendingBatches.put(identityKey, batch);

                BackgroundThread.getHandler().postDelayed(() -> {
                    final PendingBatch toDispatch;
                    synchronized (sPendingBatches) {
                        toDispatch = sPendingBatches.remove(identityKey);
                    }
                    if (toDispatch == null || toDispatch.mUris.isEmpty()) {
                        return;
                    }
                    invokeOnChangeEtc(toDispatch.mObserver, toDispatch.mSelfChange,
                            toDispatch.mUris, toDispatch.mFlags, toDispatch.mUserId);
                }, sBackgroundObserverDelay);
            } else {
                batch.mUris.addAll(uris);
                batch.mFlags |= key.mFlags;
            }
        }
    }

    /**
     * Dispatches background notifications without coalescing (legacy behavior).
     * <p>
     * Posts a delayed task to {@link BackgroundThread} per notification entry after
     * {@link #sBackgroundObserverDelay}.
     */
    private static void dispatchLegacyBackground(Key key, List<Uri> uris) {
        final Runnable task = () -> invokeOnChangeEtc(
                key.mObserver, key.mSelfChange, uris, key.mFlags, key.mUserId);
        BackgroundThread.getHandler().postDelayed(task, sBackgroundObserverDelay);
    }

    private static void invokeOnChangeEtc(IContentObserver observer, boolean selfChange,
            Collection<Uri> uris, int flags, int userId) {
        try {
            observer.onChangeEtc(selfChange, uris.toArray(new Uri[uris.size()]), flags, userId);
        } catch (RemoteException ignored) {
            // Observer process is dead; safely ignore Binder IPC failure.
        }
    }

    /**
     * Sets the delay for background observer dispatches for testing purposes.
     */
    @VisibleForTesting
    static void setBackgroundObserverDelayForTesting(long delayMs) {
        sBackgroundObserverDelay = delayMs;
    }

    /**
     * Resets the delay for background observer dispatches to default for testing purposes.
     */
    @VisibleForTesting
    static void resetBackgroundObserverDelayForTesting() {
        sBackgroundObserverDelay = DEFAULT_BACKGROUND_OBSERVER_DELAY;
    }
}
