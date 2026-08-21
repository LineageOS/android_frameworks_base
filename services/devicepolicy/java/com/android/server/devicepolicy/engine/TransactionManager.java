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

package com.android.server.devicepolicy.engine;

import android.annotation.NonNull;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.util.Objects;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;

/**
 * Transaction manager for engine data. This is the sole owner of the {@link
 * ReentrantReadWriteLock}, the internal {@link Store}, and the {@link PolicyTopology}.
 */
public class TransactionManager {

    private final ReentrantReadWriteLock mLock = new ReentrantReadWriteLock();

    @GuardedBy("mLock")
    private final Store mStore;

    @GuardedBy("mLock")
    private final PolicyTopology mTopology;

    private final ReadTransaction mReadTransaction;

    /**
     * Constructs the transaction manager.
     *
     * @param onWrite A runnable to execute after each write transaction that requested persistence.
     */
    public TransactionManager(@NonNull Runnable onWrite) {
        Objects.requireNonNull(onWrite);
        mStore = new Store(onWrite);
        mTopology = new PolicyTopology();
        mReadTransaction = new ReadTransaction();
    }

    /** Internal access for tests. */
    @VisibleForTesting
    ReadOnlyTopology getTopology() {
        return mTopology;
    }

    /** Executes a block of code within a read-only transaction boundary. */
    public <T> T readTransaction(@NonNull Function<ReadTransaction, T> action) {
        Objects.requireNonNull(action);
        mLock.readLock().lock();
        try {
            return action.apply(mReadTransaction);
        } finally {
            mLock.readLock().unlock();
        }
    }

    /**
     * Executes a block of code within a mutable transaction boundary, followed by a persistent
     * write if requested via {@link WriteTransaction#requestPersist}.
     *
     * @param <T> return type of the transaction.
     */
    public <T> T writeTransaction(@NonNull Function<WriteTransaction, T> action) {
        Objects.requireNonNull(action);
        WriteTransaction writeTx = new WriteTransaction();
        mLock.writeLock().lock();
        boolean writeLockHeld = true;
        try {
            T result = action.apply(writeTx);
            if (writeTx.shouldPersist()) {
                // Downgrading to read lock for the duration of disk write.
                // Why this is safe: RRWL guarantees that non-reentrant readers are not allowed
                // until all write locks held by the writing thread have been released. This means
                // the thread currently holding the write lock will be able to grab the read lock
                // immediately here. And until this read lock is held, no other write lock will be
                // grabbed, which means no other write transaction can occur while data is being
                // written to disk. And because writing data to disk doesn't mutate data in memory,
                // read transactions are safe to proceed concurrently.
                mLock.readLock().lock();
                try {
                    mLock.writeLock().unlock();
                    writeLockHeld = false;
                    mStore.write();
                } finally {
                    mLock.readLock().unlock();
                }
            }
            return result;
        } finally {
            if (writeLockHeld) {
                mLock.writeLock().unlock();
            }
        }
    }

    /**
     * A transaction boundary providing atomic, read-only access to the device policy engine's data
     * and topology. This way read-only queries can be implemented as methods accepting a
     * ReadTransaction instance, and they won't be able to mutate state by accident.
     */
    public class ReadTransaction {
        private ReadTransaction() {}

        /** Returns a read-only view of the data store. */
        @NonNull
        public ReadOnlyStore getStore() {
            return mStore;
        }

        /** Returns a read-only view of the policy topology graph. */
        @NonNull
        public ReadOnlyTopology getTopology() {
            return mTopology;
        }
    }

    /**
     * A transaction boundary providing atomic, mutable access to the device policy engine's data
     * and topology. Upon completion of this transaction, any changes made to the store are
     * automatically persisted if requested using {@link WriteTransaction#requestPersist()}.
     *
     * <p>It extends ReadTransaction so that a read-only queries can be invoked inside mutating
     * code.
     */
    public class WriteTransaction extends ReadTransaction {
        private boolean mShouldPersist = false;

        private WriteTransaction() {}

        /** Returns the mutable data store. */
        @Override
        @NonNull
        public Store getStore() {
            return mStore;
        }

        /** Returns the mutable policy topology graph. */
        @Override
        @NonNull
        public PolicyTopology getTopology() {
            return mTopology;
        }

        /**
         * Signals that the engine state has been mutated and changes should be persisted to disk
         * upon completion of the transaction.
         */
        public void requestPersist() {
            mShouldPersist = true;
        }

        private boolean shouldPersist() {
            return mShouldPersist;
        }
    }
}
