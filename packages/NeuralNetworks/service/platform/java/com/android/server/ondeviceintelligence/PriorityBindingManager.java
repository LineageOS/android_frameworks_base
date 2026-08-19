/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.ondeviceintelligence;

import android.annotation.Nullable;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Binder;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseIntArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

public class PriorityBindingManager<T extends ServiceConnector<?>> {
    private static final String TAG = "PriorityBindingManager";
    private final Object mLock = new Object();
    private final Function<Integer, T> mConnectionFactory;
    private final Predicate<T> mConnectionValidator;
    private final ActivityManager mActivityManager;

    @GuardedBy("mLock")
    private final SparseIntArray mJobCountsByUid = new SparseIntArray();

    @GuardedBy("mLock")
    private final ArraySet<Integer> mTopAppUids = new ArraySet<>();

    @GuardedBy("mLock")
    private final ArraySet<Integer> mFgsPriorityUids = new ArraySet<>();

    @GuardedBy("mLock")
    private T mTopAppConnection;

    @GuardedBy("mLock")
    private T mFgsPriorityConnection;

    /**
     * @param context the context
     * @param connectionFactory factory to create a new ServiceConnector given binding flags
     */
    public PriorityBindingManager(Context context, Function<Integer, T> connectionFactory) {
        this(context, connectionFactory, null);
    }

    /**
     * @param context the context
     * @param connectionFactory factory to create a new ServiceConnector given binding flags
     * @param connectionValidator optional predicate to validate whether an existing connection is
     *     still valid for the current configuration
     */
    public PriorityBindingManager(
            Context context,
            Function<Integer, T> connectionFactory,
            @Nullable Predicate<T> connectionValidator) {
        mConnectionFactory = connectionFactory;
        mConnectionValidator = connectionValidator;
        mActivityManager = context != null ? context.getSystemService(ActivityManager.class) : null;
    }

    public void trackJobElevated(int uid) {
        int importance = ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED;
        if (mActivityManager != null) {
            final long identity = Binder.clearCallingIdentity();
            try {
                importance = mActivityManager.getUidImportance(uid);
            } catch (SecurityException | IllegalStateException e) {
                Slog.w(TAG, "Failed to query UID importance for " + uid, e);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }
        synchronized (mLock) {
            int jobCount = mJobCountsByUid.get(uid, 0);
            mJobCountsByUid.put(uid, jobCount + 1);
            updateUidPriorityLocked(uid, importance);
        }
    }

    public void untrackJobElevated(int uid) {
        synchronized (mLock) {
            int index = mJobCountsByUid.indexOfKey(uid);
            if (index >= 0) {
                int jobCount = mJobCountsByUid.valueAt(index);
                if (jobCount <= 1) {
                    mJobCountsByUid.removeAt(index);
                    releasePriorityBindingLocked(uid);
                } else {
                    mJobCountsByUid.setValueAt(index, jobCount - 1);
                }
            }
        }
    }

    /** Updates UID priority directly from the central UID importance listener. */
    public void onUidImportance(int uid, int importance) {
        synchronized (mLock) {
            if (mJobCountsByUid.indexOfKey(uid) >= 0) {
                updateUidPriorityLocked(uid, importance);
            }
        }
    }

    /** Invalidates and unbinds all active priority connections. */
    public void invalidateConnections() {
        synchronized (mLock) {
            if (mTopAppConnection != null) {
                mTopAppConnection.unbind();
                mTopAppConnection = null;
            }
            if (mFgsPriorityConnection != null) {
                mFgsPriorityConnection.unbind();
                mFgsPriorityConnection = null;
            }
            mTopAppUids.clear();
            mFgsPriorityUids.clear();
        }
    }

    public void shutdown() {
        synchronized (mLock) {
            mJobCountsByUid.clear();
            releasePriorityBindingAllUidsLocked();
        }
    }

    @GuardedBy("mLock")
    private void updateUidPriorityLocked(int uid, int importance) {
        if (importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
            ensureTopAppBindingLocked(uid);
        } else if (importance
                <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE) {
            ensureFgsPriorityBindingLocked(uid);
        } else {
            releasePriorityBindingLocked(uid);
        }
    }

    @GuardedBy("mLock")
    private void ensureTopAppBindingLocked(int uid) {
        if (mJobCountsByUid.indexOfKey(uid) < 0) return;

        mFgsPriorityUids.remove(uid);
        maybeUnbindFgsLocked();

        mTopAppUids.add(uid);
        if (mTopAppConnection != null
                && mConnectionValidator != null
                && !mConnectionValidator.test(mTopAppConnection)) {
            mTopAppConnection.unbind();
            mTopAppConnection = null;
        }
        if (mTopAppConnection == null) {
            mTopAppConnection = mConnectionFactory.apply(Context.BIND_SCHEDULE_LIKE_TOP_APP);
            if (mTopAppConnection != null) {
                var unused = mTopAppConnection.connect();
            }
        }
    }

    @GuardedBy("mLock")
    private void ensureFgsPriorityBindingLocked(int uid) {
        if (mJobCountsByUid.indexOfKey(uid) < 0) return;

        mTopAppUids.remove(uid);
        maybeUnbindTopAppLocked();

        mFgsPriorityUids.add(uid);
        if (mFgsPriorityConnection != null
                && mConnectionValidator != null
                && !mConnectionValidator.test(mFgsPriorityConnection)) {
            mFgsPriorityConnection.unbind();
            mFgsPriorityConnection = null;
        }
        if (mFgsPriorityConnection == null) {
            mFgsPriorityConnection = mConnectionFactory.apply(Context.BIND_FOREGROUND_SERVICE);
            if (mFgsPriorityConnection != null) {
                var unused = mFgsPriorityConnection.connect();
            }
        }
    }

    @GuardedBy("mLock")
    private void releasePriorityBindingLocked(int uid) {
        mTopAppUids.remove(uid);
        mFgsPriorityUids.remove(uid);
        maybeUnbindTopAppLocked();
        maybeUnbindFgsLocked();
    }

    @GuardedBy("mLock")
    private void releasePriorityBindingAllUidsLocked() {
        mTopAppUids.clear();
        mFgsPriorityUids.clear();
        maybeUnbindTopAppLocked();
        maybeUnbindFgsLocked();
    }

    @GuardedBy("mLock")
    private void maybeUnbindTopAppLocked() {
        if (mTopAppUids.isEmpty() && mTopAppConnection != null) {
            mTopAppConnection.unbind();
            mTopAppConnection = null;
        }
    }

    @GuardedBy("mLock")
    private void maybeUnbindFgsLocked() {
        if (mFgsPriorityUids.isEmpty() && mFgsPriorityConnection != null) {
            mFgsPriorityConnection.unbind();
            mFgsPriorityConnection = null;
        }
    }

    @VisibleForTesting
    public T getTopAppConnection() {
        synchronized (mLock) {
            return mTopAppConnection;
        }
    }

    @VisibleForTesting
    public Set<Integer> getTopAppUids() {
        synchronized (mLock) {
            return Set.copyOf(mTopAppUids);
        }
    }

    @VisibleForTesting
    public T getFgsPriorityConnection() {
        synchronized (mLock) {
            return mFgsPriorityConnection;
        }
    }

    @VisibleForTesting
    public Set<Integer> getFgsPriorityUids() {
        synchronized (mLock) {
            return Set.copyOf(mFgsPriorityUids);
        }
    }

    @VisibleForTesting
    public SparseIntArray getJobCountsByUid() {
        synchronized (mLock) {
            return mJobCountsByUid.clone();
        }
    }

    @VisibleForTesting
    public void resetForTesting() {
        synchronized (mLock) {
            mJobCountsByUid.clear();
            releasePriorityBindingAllUidsLocked();
        }
    }
}
