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
import android.annotation.Nullable;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.PowerManager;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Synchronizes the display state for a Computer Control session to be ready for interactions.
 *
 * <p>This class is responsible for managing the power state and wake locks of a display
 * used for Computer Control. It ensures that the display is turned on and fully drawn before
 * interactions (such as touch or key events) are processed, and it optionally manages turning the
 * display off when interactions are complete to save resources.
 *
 * <p>Usage summary:
 * <ul>
 *   <li>Call {@link #obtainInteractionHandle()} to acquire an {@link InteractionHandle} before
 *       starting an interaction that requests the display to be on for the entire duration of the
 *       interaction. This acquires a wake lock to keep the display awake. Close the
 *       {@link InteractionHandle} when the interaction is finished. When all handles are closed,
 *       the display may be turned off if {@link #setShouldTurnOffWhenInactive(boolean)} is set to
 *       true.
 *   <li>Call {@link #ensureDisplayOn(CancellationSignal, Consumer)} to wait until the display is
 *       fully ready for interactions (i.e. turned on and drawn). This does not acquire a wake
 *       lock, so the display may turn off on its own after the timeout.
 * </ul>
 */
final class ComputerControlPowerSynchronizer implements AutoCloseable {
    private static final String TAG = ComputerControlPowerSynchronizer.class.getSimpleName();

    // The maximum amount of time to wait for the display to turn on or off.
    private static final long DISPLAY_STATE_SYNC_TIMEOUT_MS = 5_000L;

    private final Object mLock = new Object();
    private final Callback mCallback;

    @GuardedBy("mLock")
    private boolean mIsClosed;
    @GuardedBy("mLock")
    private boolean mIsDisplayOn = true;
    @GuardedBy("mLock")
    private boolean mShouldTurnOffWhenInactive;
    @GuardedBy("mLock")
    private int mActiveHandles = 0;

    private static final int STATE_IDLE = 0;
    private static final int STATE_WAITING_FOR_DISPLAY_ON = 1;
    private static final int STATE_WAITING_FOR_DELAY = 2;
    private static final int STATE_WAITING_FOR_DRAW = 3;

    /**
     * The wakeup sequence consists of the following states, which progress in order:
     * <ol>
     *   <li>{@link #STATE_IDLE}: No active wakeup sequence.
     *   <li>{@link #STATE_WAITING_FOR_DISPLAY_ON}: Waiting for the display to report it is on.
     *   <li>{@link #STATE_WAITING_FOR_DELAY}: Waiting for a 1-second delay. This delay is
     *       necessary to address a race between our custom rendering pipeline and window draw
     *       requests when the display is turning on (see b/490438004). For now, we attempt to
     *       wait until the initial window draw is complete.
     *   <li>{@link #STATE_WAITING_FOR_DRAW}: Waiting for the window draw to complete after
     *       calling {@link Callback#forceWindowDraw()}.
     * </ol>
     */
    @GuardedBy("mLock")
    private int mWakeupState = STATE_IDLE;
    @GuardedBy("mLock")
    private final List<Consumer<Boolean>> mPendingWakeupListeners = new ArrayList<>();
    @GuardedBy("mLock")
    @Nullable
    private ScheduledFuture<?> mTimeoutFuture;
    @GuardedBy("mLock")
    @Nullable
    private ScheduledFuture<?> mDelayFuture;

    private final ScheduledExecutorService mScheduler;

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

        /**
         * Force a new frame to be drawn on the display. This must be followed by a
         * {@link #notifyWindowDrawComplete()} call.
         */
        boolean forceWindowDraw();

        /** Turn on the display. */
        void turnDisplayOn();

        /** Turn off the display. */
        void turnDisplayOff();
    }

    ComputerControlPowerSynchronizer(
            @NonNull PowerManager.WakeLock wakeLock,
            @NonNull Callback callback,
            @NonNull ScheduledExecutorService scheduledExecutorService) {
        mPowerManagerWakeLock = wakeLock;
        mCallback = callback;
        mScheduler = scheduledExecutorService;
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

    /**
     * Obtains an interaction handle and waits for the display to be ready.
     *
     * <p>This method resets the inactivity timer. If the device was previously sleeping, this
     * method wakes it up and waits until the display state transition is complete.
     *
     * <p><strong>Note:</strong> This is a blocking call and should only be called from auxiliary
     * threads (e.g. binder threads).
     *
     * @return a {@link InteractionHandle} that must be closed when the interaction is finished.
     */
    // TODO: b/448307563 - Convert screenshot request to be async and remove.
    InteractionHandle obtainInteractionHandleSync() {
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        awaitDisplayOnAsync(null, future::complete);
        final InteractionHandle wakeLock = obtainInteractionHandle();
        try {
            future.get(DISPLAY_STATE_SYNC_TIMEOUT_MS * 2, TimeUnit.MILLISECONDS);
            return wakeLock;
        } catch (Exception e) {
            wakeLock.close();
            throw new RuntimeException("Timeout or error waiting for display state sync", e);
        }
    }

    /**
     * Ensures the display is turned on and ready for interaction.
     * Starts the asynchronous process to wake the display and wait for it to be drawn.
     *
     * @param cancellationSignal signal to cancel the request.
     * @param listener           callback invoked with true on success, false on timeout or error.
     */
    void ensureDisplayOn(@Nullable CancellationSignal cancellationSignal,
            @NonNull Consumer<Boolean> listener) {
        awaitDisplayOnAsync(cancellationSignal, listener);
        mCallback.turnDisplayOn();
    }

    void notifyDisplayState(boolean isDisplayOn) {
        synchronized (mLock) {
            if (mIsDisplayOn == isDisplayOn) {
                return;
            }
            mIsDisplayOn = isDisplayOn;
            Slog.d(TAG, "Display power state changed: mIsDisplayOn=" + mIsDisplayOn);

            if (isDisplayOn && mWakeupState == STATE_WAITING_FOR_DISPLAY_ON) {
                mWakeupState = STATE_WAITING_FOR_DELAY;
                mDelayFuture = mScheduler.schedule(() -> {
                    synchronized (mLock) {
                        if (mWakeupState == STATE_WAITING_FOR_DELAY) {
                            mWakeupState = STATE_WAITING_FOR_DRAW;
                            if (!mCallback.forceWindowDraw()) {
                                Slog.w(TAG, "forceWindowDraw failed, aborting wakeup sequence");
                                fireWakeupListenersLocked(false);
                                resetWakeupStateLocked();
                            }
                        }
                    }
                }, 1, TimeUnit.SECONDS);
            }
        }
    }

    void notifyWindowDrawComplete() {
        synchronized (mLock) {
            if (mWakeupState == STATE_WAITING_FOR_DRAW) {
                fireWakeupListenersLocked(true);
                resetWakeupStateLocked();
            }
        }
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
                fireWakeupListenersLocked(false);
                resetWakeupStateLocked();
                if (mActiveHandles > 0) {
                    mPowerManagerWakeLock.release();
                    mActiveHandles = 0;
                }
                mLock.notifyAll();
            }
        });
    }

    private void awaitDisplayOnAsync(@Nullable CancellationSignal cancellationSignal,
            @NonNull Consumer<Boolean> listener) {
        synchronized (mLock) {
            if (mIsClosed) {
                mScheduler.execute(() -> listener.accept(false));
                return;
            }

            if (mWakeupState != STATE_IDLE) {
                // There is an ongoing wakeup sequence, so join the ongoing sequence.
                mPendingWakeupListeners.add(listener);
            } else {
                if (mIsDisplayOn) {
                    // There is no ongoing wakeup sequence and the display is already on,
                    // so assume the display is fully ready and notify the listener immediately.
                    mScheduler.execute(() -> listener.accept(true));
                    return;
                }

                // Start the wakeup sequence.
                mWakeupState = STATE_WAITING_FOR_DISPLAY_ON;
                mPendingWakeupListeners.add(listener);

                mTimeoutFuture = mScheduler.schedule(() -> {
                    synchronized (mLock) {
                        if (mWakeupState != STATE_IDLE) {
                            Slog.w(TAG, "Wakeup sequence timed out in state " + mWakeupState);
                            fireWakeupListenersLocked(false);
                            resetWakeupStateLocked();
                        }
                    }
                }, DISPLAY_STATE_SYNC_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            }

            if (cancellationSignal != null) {
                cancellationSignal.setOnCancelListener(() -> {
                    synchronized (mLock) {
                        if (mPendingWakeupListeners.remove(listener)) {
                            if (mPendingWakeupListeners.isEmpty() && mWakeupState != STATE_IDLE) {
                                Slog.i(TAG, "All listeners cancelled, aborting wakeup sequence");
                                resetWakeupStateLocked();
                            }
                        }
                    }
                });
            }
        }
    }

    @GuardedBy("mLock")
    private void fireWakeupListenersLocked(boolean success) {
        if (mPendingWakeupListeners.isEmpty()) {
            return;
        }
        var listeners = new ArrayList<>(mPendingWakeupListeners);
        mPendingWakeupListeners.clear();

        mScheduler.execute(() -> listeners.forEach(listener -> listener.accept(success)));
    }

    @GuardedBy("mLock")
    private void resetWakeupStateLocked() {
        mWakeupState = STATE_IDLE;
        if (mTimeoutFuture != null) {
            mTimeoutFuture.cancel(false);
            mTimeoutFuture = null;
        }
        if (mDelayFuture != null) {
            mDelayFuture.cancel(false);
            mDelayFuture = null;
        }
    }

}
