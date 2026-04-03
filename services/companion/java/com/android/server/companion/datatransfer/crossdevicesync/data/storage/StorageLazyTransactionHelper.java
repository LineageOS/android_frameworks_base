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
package com.android.server.companion.datatransfer.crossdevicesync.data.storage;

import android.annotation.Nullable;
import android.util.Log;

import com.android.internal.infra.AndroidFuture;
import com.android.internal.util.FunctionalUtils.ThrowingConsumer;
import com.android.internal.util.FunctionalUtils.ThrowingFunction;
import com.android.server.companion.datatransfer.crossdevicesync.common.Clock;
import com.android.server.companion.datatransfer.crossdevicesync.common.DebugConfig;
import com.android.server.companion.datatransfer.crossdevicesync.common.DelayedExecutor;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;

/** Helper class managing data store lazy open/close. */
public class StorageLazyTransactionHelper {
    private static final boolean DEBUG = DebugConfig.DEBUG_DATA_STORE;
    private static final String TAG = "StorageLazyHelper";

    // Grace period to keep data store open after being accessed.
    private static final long DATASTORE_KEEP_OPEN_MS = 5000;

    private final IStorage mStorage;
    private final DelayedExecutor mDelayedExecutor;
    private final Clock mClock;
    private final Runnable mTimeoutRunnable = this::onTimeout;

    private long mLastAccessTime = -1;

    public StorageLazyTransactionHelper(
            IStorage storage, DelayedExecutor delayedExecutor, Clock clock) {
        mStorage = storage;
        mDelayedExecutor = delayedExecutor;
        mClock = clock;
    }

    /** Lazily open the storage and apply a transaction. Must be called in IO thread. */
    public void transact(ThrowingConsumer<IStorage> transactionApplier) throws Exception {
        ensureOpen();
        mStorage.transact(transactionApplier);
    }

    /** Lazily open the storage and apply a transaction. Must be called in IO thread. */
    @Nullable
    public <T> T transactAndReturn(ThrowingFunction<IStorage, T> transactionApplier)
            throws Exception {
        ensureOpen();
        return mStorage.transactAndReturn(transactionApplier);
    }

    /** Proxy to IStorage.submitToIoThread */
    public <U> AndroidFuture<U> submitToIoThread(Callable<U> callable) {
        return mStorage.submitToIoThread(callable);
    }

    /** Proxy to IStorage.getIoThreadExecutor */
    public Executor getIoThreadExecutor() {
        return mStorage.getIoThreadExecutor();
    }

    /** Poll the storage and refresh timeout. Must be called in IO thread. */
    private void ensureOpen() {
        if (!mStorage.isOpen()) {
            mStorage.open();
        }
        mLastAccessTime = mClock.elapsedRealtime();
        mDelayedExecutor.cancel(mTimeoutRunnable);
        mDelayedExecutor.executeDelayed(mTimeoutRunnable, DATASTORE_KEEP_OPEN_MS);
    }

    private void onTimeout() {
        // Use IO thread for closing the storage after all pending transactions are completed.
        mStorage.getIoThreadExecutor()
                .execute(
                        () -> {
                            if (mClock.elapsedRealtime() - mLastAccessTime
                                    >= DATASTORE_KEEP_OPEN_MS) {
                                if (DEBUG) {
                                    Log.d(TAG, "Closing data store due to timeout.");
                                }
                                if (mStorage.isOpen()) {
                                    mStorage.close();
                                }
                            }
                        });
    }

    /** Explicitly request the storage to close before the timeout. Must be called in IO thread. */
    public void close() {
        mDelayedExecutor.cancel(mTimeoutRunnable);
        if (DEBUG) {
            Log.d(TAG, "Closing data store due to explicit request.");
        }
        if (mStorage.isOpen()) {
            mStorage.close();
        }
    }
}
