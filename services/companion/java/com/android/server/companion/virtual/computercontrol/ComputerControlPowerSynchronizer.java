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

package com.android.server.companion.virtual.computercontrol;

import android.annotation.NonNull;
import android.os.Binder;
import android.os.PowerManager;

import com.android.internal.annotations.GuardedBy;

/**
 * Synchronizes the display state for a Computer Control session to be ready for interactions.
 */
final class ComputerControlPowerSynchronizer implements AutoCloseable {
    private static final String TAG = ComputerControlPowerSynchronizer.class.getSimpleName();

    private final Object mLock = new Object();
    private final Callback mCallback;

    @GuardedBy("mLock")
    private boolean mIsClosed;
    @GuardedBy("mLock")
    private boolean mShouldTurnOffWhenInactive;
    @GuardedBy("mLock")
    private int mActiveHandles = 0;

    private final PowerManager.WakeLock mPowerManagerWakeLock;

    private final InteractionHandle mInteractionHandleImpl = new InteractionHandle() {
        @Override
        public void close() {
            Binder.withCleanCallingIdentity(() -> {
                synchronized (mLock) {
                    if (mIsClosed) {
                        return;
                    }
                    if (mActiveHandles <= 0) {
                        throw new IllegalStateException(
                                "All interaction handles are already closed!");
                    }
                    mActiveHandles--;
                    if (mActiveHandles == 0) {
                        mPowerManagerWakeLock.release();
                        if (mShouldTurnOffWhenInactive) {
                            mCallback.turnDisplayOff();
                        }
                    }
                }
            });
        }
    };

    /**
     * An interaction handle that will keep the display awake for the entire duration while it is
     * held, until closed. It should be held when performing long-running interaction on the
     * display.
     *
     * <p><strong>Warning:</strong> {@link #close()} must be called exactly once.
     */
    static class InteractionHandle implements AutoCloseable {
        private InteractionHandle() {
        }

        @Override
        public void close() {
        }
    }

    /** Callbacks for {@link ComputerControlPowerSynchronizer}. */
    interface Callback {

        /** Turn on the display. */
        void turnDisplayOn();

        /** Turn off the display. */
        void turnDisplayOff();
    }

    ComputerControlPowerSynchronizer(
            @NonNull PowerManager.WakeLock wakeLock,
            @NonNull Callback callback) {
        mPowerManagerWakeLock = wakeLock;
        mCallback = callback;
    }

    /**
     * Obtains an {@link InteractionHandle}.
     *
     * <p>This method resets the inactivity timer. If the device was previously sleeping, this
     * method wakes it up.
     *
     * @return a {@link InteractionHandle} that must be closed when the interaction is finished.
     */
    InteractionHandle obtainInteractionHandle() {
        Binder.withCleanCallingIdentity(() -> {
            synchronized (mLock) {
                if (mActiveHandles == 0) {
                    mPowerManagerWakeLock.acquire();
                }
                mActiveHandles++;
            }
        });
        return mInteractionHandleImpl;
    }

    void setShouldTurnOffWhenInactive(boolean shouldTurnOffWhenInactive) {
        Binder.withCleanCallingIdentity(() -> {
            synchronized (mLock) {
                if (shouldTurnOffWhenInactive == mShouldTurnOffWhenInactive) {
                    return;
                }
                mShouldTurnOffWhenInactive = shouldTurnOffWhenInactive;
                if (mActiveHandles == 0) {
                    if (shouldTurnOffWhenInactive) {
                        mCallback.turnDisplayOff();
                    } else {
                        mCallback.turnDisplayOn();
                    }
                }
            }
        });
    }

    @Override
    public void close() {
        Binder.withCleanCallingIdentity(() -> {
            synchronized (mLock) {
                if (mIsClosed) {
                    return;
                }
                mIsClosed = true;
                if (mActiveHandles > 0) {
                    mActiveHandles = 0;
                }
            }
        });
    }
}
