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

package com.android.server;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.hardware.motioncontext.EventDeliveryReason;
import android.hardware.motioncontext.IMotionContext;
import android.hardware.motioncontext.IMotionContextCallback;
import android.hardware.motioncontext.IMotionContextClient;
import android.hardware.motioncontext.MotionEvent;
import android.hardware.motioncontext.MotionState;
import android.hardware.motioncontext.MotionSubscription;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

@VisibleForTesting
final class MotionContextManager {
    /**
     * Callbacks for the client of {@link MotionContextManager} to receive events and errors.
     *
     * <p>All methods in these callbacks are executed by the {@link java.util.concurrent.Executor}
     * provided in the {@link MotionContextManager} constructor. The provided executor
     * must guarantee sequential execution to ensure that motion events are delivered
     * and processed chronologically.
     */
    interface ClientCallbacks {
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(prefix = {"ERROR_"}, value = {
                ERROR_NONE,
                ERROR_BINDER_DIED,
                ERROR_CLIENT_NULL,
                ERROR_REMOTE_EXCEPTION,
                ERROR_INVALID_ARGUMENT
        })
        @interface ErrorCode {}

        /** No error. */
        int ERROR_NONE = 0;
        /** Error indicating that the binder to the MotionContext service has died. */
        int ERROR_BINDER_DIED = 1;
        /** Error indicating that the MotionContext client is null/disconnected. */
        int ERROR_CLIENT_NULL = 2;
        /** Error indicating that a RemoteException occurred in communication with the service. */
        int ERROR_REMOTE_EXCEPTION = 3;
        /** Error indicating that an invalid argument was passed to a method. */
        int ERROR_INVALID_ARGUMENT = 4;

        /**
         * Called when a valid motion event is received from the MotionContext service.
         * See IMotionContextCallback.onMotionEvent for more details.
         *
         * @param event The motion event received.
         */
        void onMotionEvent(MotionEvent event);

        /**
         * Called when the MotionContext service reports an error.
         * See IMotionContextCallback.onMotionContextError for more details.
         *
         * @param errorCode The error code reported by the service.
         */
        void onMotionContextError(byte errorCode);

        /**
         * Called when an internal service error occurs in {@link MotionContextManager}.
         *
         * @param errorCode One of the {@code ERROR_} constants defined in {@link ClientCallbacks}.
         */
        void onServiceError(@ErrorCode int errorCode);
    }

    private static final String TAG = "MotionContextManager";

    private final ClientCallbacks mClientCallbacks;
    private final Executor mCallbackExecutor;

    private final Object mLock = new Object();
    private final Object mConfigLock = new Object();

    @GuardedBy("mLock")
    private IMotionContextClient mClient;
    @GuardedBy("mLock")
    private IBinder mServiceBinder;
    @GuardedBy("mLock")
    private final ArrayList<MotionSubscription> mSubscriptions = new ArrayList<>();
    // A cookie provided by the MotionContextManager with each subscription request. This cookie
    // is returned by the MotionContext service in the onMotionContextError callback if the
    // subscription request fails, and is logged for debugging purposes.
    @GuardedBy("mLock")
    private int mCookie = 0;

    private final IBinder.DeathRecipient mDeathRecipient = new MotionContextDeathRecipient(this);

    /**
     * Creates and initializes a new MotionContextManager.
     *
     * @param clientCallbacks The callbacks to handle events and errors.
     * @param callbackExecutor The executor to dispatch callbacks on. Must guarantee sequential
     *                         execution.
     * @param service The IMotionContext service interface. Must not be null.
     * @return A valid {@link MotionContextManager} instance, or {@code null} if
     *         initialization fails.
     */
    public static @Nullable MotionContextManager create(@NonNull ClientCallbacks clientCallbacks,
            @NonNull Executor callbackExecutor, @NonNull IMotionContext service) {
        Objects.requireNonNull(service);
        MotionContextManager manager = new MotionContextManager(clientCallbacks, callbackExecutor);
        if (manager.connect(service)) {
            return manager;
        }
        return null;
    }

    /**
     * Private constructor for initializing manager internals.
     * All external instantiation should use the {@link #create} factory method.
     *
     * @param clientCallbacks The callbacks to handle events and errors.
     * @param callbackExecutor The executor to dispatch callbacks on.
     */
    private MotionContextManager(@NonNull ClientCallbacks clientCallbacks,
            @NonNull Executor callbackExecutor) {
        mClientCallbacks = Objects.requireNonNull(clientCallbacks);
        mCallbackExecutor = Objects.requireNonNull(callbackExecutor);
    }

    /**
     * Connects to the remote MotionContext service.
     *
     * <p>Links to death recipient, registers client callbacks, and captures client proxy. If any
     * step fails, connection is fully undone. Outbound IPCs are executed outside {@code mLock}
     * to avoid deadlocks and unbounded blocking.
     *
     * @param service The remote service interface to bind against.
     * @return {@code true} if connection was established successfully, {@code false} otherwise.
     */
    private boolean connect(@NonNull IMotionContext service) {
        IBinder serviceBinder = service.asBinder();
        if (serviceBinder == null) {
            Slog.e(TAG, "Failed to link to death for MotionContext service: binder is null");
            return false;
        }
        try {
            serviceBinder.linkToDeath(mDeathRecipient, 0);
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to link to death for MotionContext service", e);
            return false;
        }

        MotionContextCallbacks motionContextCallbacks = new MotionContextCallbacks(this);
        IMotionContextClient client;
        try {
            client = service.registerClient(motionContextCallbacks);
            if (client == null) {
                Slog.e(TAG, "Failed to register motion context client: returned null");
                unlinkToDeathQuietly(serviceBinder);
                return false;
            }
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to register motion context client", e);
            unlinkToDeathQuietly(serviceBinder);
            return false;
        }

        synchronized (mLock) {
            mServiceBinder = serviceBinder;
            mClient = client;
        }
        return true;
    }

    /**
     * Unlinks the death recipient from the provided binder, ignoring if already unlinked.
     */
    private void unlinkToDeathQuietly(@Nullable IBinder binder) {
        if (binder != null) {
            try {
                binder.unlinkToDeath(mDeathRecipient, 0);
            } catch (NoSuchElementException e) {
                Slog.e(TAG, "Failed to unlink to death for MotionContext service", e);
            }
        }
    }

    /**
     * Returns true if the MotionContext service is available and connected, otherwise false.
     */
    public boolean isValid() {
        synchronized (mLock) {
            return mClient != null;
        }
    }

    /**
     * Disables the MotionContextManager, preventing further use.
     */
    public void disable() {
        IMotionContextClient clientToClose;
        IBinder binderToUnlink;
        int cookie;

        synchronized (mLock) {
            clientToClose = mClient;
            binderToUnlink = mServiceBinder;

            // Clear subscriptions unconditionally
            mSubscriptions.clear();

            if (clientToClose == null) {
                return; // Already disabled or invalid but memory is cleared
            }

            cookie = ++mCookie;

            // Clear references immediately to guard callbacks and early returns
            mClient = null;
            mServiceBinder = null;
        }

        // Offload IPC cleanup to a shared background executor to avoid blocking critical
        // system threads
        if (clientToClose != null) {
            BackgroundThread.getExecutor().execute(() -> {
                synchronized (mConfigLock) {
                    try {
                        clientToClose.configureMotionSubscription(
                                new MotionSubscription[0], cookie);
                    } catch (RemoteException e) {
                        Slog.e(TAG, "Failed to unsubscribe during disable", e);
                    }
                }
            });
        }

        unlinkToDeathQuietly(binderToUnlink);
    }

    /**
     * Called when the MotionContext service has died.
     * Cleans up any remaining state and informs the client via the ClientCallbacks.
     */
    private void onBinderDied() {
        Slog.e(TAG, "MotionContext service has died.");
        // TODO(b/535213216): reconnect to the MotionContext HAL when the binder dies
        synchronized (mLock) {
            if (mClient == null) {
                return;
            }
            mServiceBinder = null;
            mClient = null;
        }
        executeCallbackSafe(() ->
                mClientCallbacks.onServiceError(ClientCallbacks.ERROR_BINDER_DIED));
    }

    /**
     * Unsubscribes from all MotionContext events.
     */
    public void unsubscribe() {
        boolean isClientNull = false;
        @ClientCallbacks.ErrorCode int error = ClientCallbacks.ERROR_NONE;
        synchronized (mConfigLock) {
            synchronized (mLock) {
                if (mClient == null) {
                    isClientNull = true;
                }
            }

            if (!isClientNull) {
                error = configureMotionSubscriptionSafe(
                        "Failed to unsubscribe from motion context", new ArrayList<>());
            }
        }
        if (isClientNull || error == ClientCallbacks.ERROR_CLIENT_NULL) {
            Slog.w(TAG, "unsubscribe() called while manager is disabled/invalid");
            return;
        }
        if (error != ClientCallbacks.ERROR_NONE) {
            @ClientCallbacks.ErrorCode final int finalError = error;
            executeCallbackSafe(() -> mClientCallbacks.onServiceError(finalError));
        }
    }

    /**
     * Unsubscribes from MotionContext events for the given state.
     *
     * @param targetState The state to unsubscribe from.
     */
    public void unsubscribeForState(byte targetState) {
        if (!isValidTargetState(targetState)) {
            Slog.w(TAG, "unsubscribeForState() called with invalid targetState: " + targetState);
            executeCallbackSafe(() ->
                    mClientCallbacks.onServiceError(ClientCallbacks.ERROR_INVALID_ARGUMENT));
            return;
        }
        boolean isClientNull = false;
        @ClientCallbacks.ErrorCode int error = ClientCallbacks.ERROR_NONE;
        synchronized (mConfigLock) {
            List<MotionSubscription> newSubscriptions = null;

            synchronized (mLock) {
                if (mClient == null) {
                    isClientNull = true;
                } else {
                    newSubscriptions = deepCopySubscriptions(mSubscriptions);
                }
            }

            if (!isClientNull && newSubscriptions != null) {
                boolean found = newSubscriptions.removeIf(sub -> sub.targetState == targetState);
                if (!found) {
                    Slog.w(TAG, "Unsubscribe request for state that is not subscribed: "
                            + targetState);
                }
                // Update the subscription. This is done even if the targetState was not found
                // in our local subscription list in case a previous subscription failed
                error = configureMotionSubscriptionSafe(
                        "Failed to unsubscribe from motion context", newSubscriptions);
            }
        }
        if (isClientNull || error == ClientCallbacks.ERROR_CLIENT_NULL) {
            Slog.w(TAG, "unsubscribeForState() called while manager is disabled/invalid");
            return;
        }
        if (error != ClientCallbacks.ERROR_NONE) {
            @ClientCallbacks.ErrorCode final int finalError = error;
            executeCallbackSafe(() -> mClientCallbacks.onServiceError(finalError));
        }
    }

    /**
     * Updates MotionContext event subscription for the given state.
     *
     * If a subscription for the given state already exists, the dwell time is updated.
     * Existing subscriptions for other states are not affected.
     *
     * @param targetState The state to subscribe to.
     * @param dwellTimeMs The minimum duration to stay in the state before triggering the event.
     */
    public void subscribeForState(byte targetState, int dwellTimeMs) {
        if (!isValidTargetState(targetState) || dwellTimeMs < 0) {
            Slog.w(TAG, "subscribeForState() called with invalid arguments. targetState: "
                    + targetState + ", dwellTimeMs: " + dwellTimeMs);
            executeCallbackSafe(() ->
                    mClientCallbacks.onServiceError(ClientCallbacks.ERROR_INVALID_ARGUMENT));
            return;
        }

        boolean isClientNull = false;
        @ClientCallbacks.ErrorCode int error = ClientCallbacks.ERROR_NONE;
        synchronized (mConfigLock) {
            List<MotionSubscription> newSubscriptions = null;
            synchronized (mLock) {
                if (mClient == null) {
                    isClientNull = true;
                } else {
                    newSubscriptions = deepCopySubscriptions(mSubscriptions);
                }
            }

            if (!isClientNull && newSubscriptions != null) {
                boolean found = false;
                for (MotionSubscription sub : newSubscriptions) {
                    if (sub.targetState == targetState) {
                        sub.dwellTimeMs = dwellTimeMs;
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    MotionSubscription newSub = new MotionSubscription();
                    newSub.targetState = targetState;
                    newSub.dwellTimeMs = dwellTimeMs;
                    newSubscriptions.add(newSub);
                }
                error = configureMotionSubscriptionSafe("Failed to configure motion subscription",
                        newSubscriptions);
            }
        }
        if (isClientNull || error == ClientCallbacks.ERROR_CLIENT_NULL) {
            Slog.w(TAG, "subscribeForState() called while manager is disabled/invalid");
            return;
        }
        if (error != ClientCallbacks.ERROR_NONE) {
            @ClientCallbacks.ErrorCode final int finalError = error;
            executeCallbackSafe(() -> mClientCallbacks.onServiceError(finalError));
        }
    }

    /**
     * Creates a deep copy of a list of {@link MotionSubscription} objects.
     *
     * This isolates in-flight changes from the live cache, ensuring that modifications
     * to the returned list do not pollute the live state if the remote transaction fails.
     *
     * @param original The original list of subscriptions.
     * @return A new list containing independent copies of the original subscriptions.
     */
    private static List<MotionSubscription> deepCopySubscriptions(
            List<MotionSubscription> original) {
        List<MotionSubscription> copy = new ArrayList<>(original.size());
        for (MotionSubscription sub : original) {
            MotionSubscription newSub = new MotionSubscription();
            newSub.targetState = sub.targetState;
            newSub.dwellTimeMs = sub.dwellTimeMs;
            copy.add(newSub);
        }
        return copy;
    }

    /**
     * Checks if the given target state is a recognized {@link MotionState}.
     *
     * @param targetState The motion state byte to validate.
     * @return {@code true} if the target state is a valid MotionState, {@code false} otherwise.
     */
    private static boolean isValidTargetState(byte targetState) {
        return targetState == MotionState.UNKNOWN
                || targetState == MotionState.STILL
                || targetState == MotionState.LOCAL_MOTION
                || targetState == MotionState.LOCATION_CHANGING_MOTION;
    }

    /**
     * Safely executes a callback on provided executor.
     *
     * <p>Absorbs {@link RejectedExecutionException} if executor is shutting down or capacity is
     * exceeded. Also absorbs {@link RuntimeException} thrown by callback runnable itself to isolate
     * core manager loops from client faults.
     *
     * @param runnable The callback task to execute.
     */
    private void executeCallbackSafe(Runnable runnable) {
        try {
            mCallbackExecutor.execute(() -> {
                try {
                    runnable.run();
                } catch (RuntimeException e) {
                    Slog.e(TAG, "Client callback threw RuntimeException", e);
                }
            });
        } catch (RejectedExecutionException e) {
            Slog.e(TAG, "Callback execution rejected", e);
        }
    }

    /**
     * Configures the active motion subscriptions over the HAL interface.
     *
     * The internal {@code mSubscriptions} cache is selectively updated only if
     * the remote IPC transaction returns successfully.
     *
     * @param failurePrefix Prefix for log messages in case of failure.
     * @param newSubscriptions The newly targeted subscription state to commit.
     * @return {@link ClientCallbacks#ERROR_NONE} on success, or a relevant error code on failure.
     */
    @GuardedBy("mConfigLock")
    private @ClientCallbacks.ErrorCode int configureMotionSubscriptionSafe(String failurePrefix,
            List<MotionSubscription> newSubscriptions) {
        IMotionContextClient client;
        int cookie;

        synchronized (mLock) {
            client = mClient;
            if (client == null) {
                Slog.e(TAG, failurePrefix + " client is null");
                return ClientCallbacks.ERROR_CLIENT_NULL;
            }
            cookie = ++mCookie;
        }

        try {
            Slog.d(TAG, "Sending configureMotionSubscription with cookie: " + cookie);
            client.configureMotionSubscription(
                    newSubscriptions.toArray(new MotionSubscription[0]), cookie);
            synchronized (mLock) {
                if (mClient != null) {
                    // TODO(b/540413176): Handle asynchronous subscription failures to prevent
                    // cache desync.
                    // Update the subscription list only if the subscription request was successful.
                    mSubscriptions.clear();
                    mSubscriptions.addAll(newSubscriptions);
                } else {
                    Slog.w(TAG,
                            "Skipping cache update, manager became disabled/invalid during IPC");
                }
            }
            return ClientCallbacks.ERROR_NONE;
        } catch (RemoteException e) {
            Slog.e(TAG, failurePrefix + " with cookie: " + cookie, e);
            return ClientCallbacks.ERROR_REMOTE_EXCEPTION;
        }
    }

    private static final class MotionContextDeathRecipient implements IBinder.DeathRecipient {
        private final WeakReference<MotionContextManager> mManagerRef;

        MotionContextDeathRecipient(MotionContextManager manager) {
            mManagerRef = new WeakReference<>(manager);
        }

        @Override
        public void binderDied() {
            MotionContextManager manager = mManagerRef.get();
            if (manager != null) {
                manager.onBinderDied();
            }
        }
    }

    /**
     * A callback implementation for the MotionContext service.
     *
     * Manages subscription filtering and event acking before forwarding events to the
     * ClientCallbacks. Also provides default implementations of required interface functions.
     */
    static final class MotionContextCallbacks extends IMotionContextCallback.Stub {
        private final WeakReference<MotionContextManager> mManagerRef;

        MotionContextCallbacks(MotionContextManager manager) {
            mManagerRef = new WeakReference<>(manager);
        }

        @Override
        @RequiresNoPermission
        public void onMotionEvent(MotionEvent event) {
            if (event == null) {
                Slog.e(TAG, "Dropping null MotionEvent");
                return;
            }

            MotionContextManager manager = mManagerRef.get();
            if (manager == null) {
                Slog.w(TAG, "onMotionEvent: Manager reference is gone");
                return;
            }

            IMotionContextClient client;
            synchronized (manager.mLock) {
                // TODO(b/548039442): Send ACKs back to standard HAL when possible even if
                // standard client has disconnected/disabled to prevent HAL stalls.
                if (manager.mClient == null) {
                    Slog.d(TAG, "Dropping event, manager is disabled/invalid");
                    return;
                }
                client = manager.mClient;
            }

            try {
                client.ackEvent(event.sequenceNumber);
            } catch (RemoteException e) {
                Slog.e(TAG, "Failed to ack motion event with sequence number: "
                        + event.sequenceNumber, e);
            }

            boolean matchesSubscription = false;
            synchronized (manager.mLock) {
                if (manager.mClient == null) {
                    Slog.d(TAG, "Dropping event, manager became disabled/invalid");
                    return;
                }
                for (MotionSubscription sub : manager.mSubscriptions) {
                    if (sub.targetState == event.currentState) {
                        if (event.durationMs < sub.dwellTimeMs) {
                            // A new subscription will always deliver an event with the current
                            // state, which can be safely ignored if the dwell time is not met.
                            // Other non-matching events should be investigated.
                            if (event.deliveryReason
                                    != EventDeliveryReason.MOTION_SUBSCRIPTION_CONFIGURED) {
                                Slog.e(TAG, "Dropping unexpected short duration event");
                            }
                            return;
                        }
                        matchesSubscription = true;
                        break;
                    }
                }
            }
            if (!matchesSubscription) {
                Slog.d(TAG, "Dropping event from MotionContext config, "
                                  + "no subscription for state: " + event.currentState);
                return;
            }

            manager.executeCallbackSafe(() -> manager.mClientCallbacks.onMotionEvent(event));
        }

        @Override
        @RequiresNoPermission
        public void onMotionContextError(byte errorCode, int cookie) {
            Slog.e(TAG, "MotionContext error: " + errorCode + " cookie: " + cookie);
            MotionContextManager manager = mManagerRef.get();
            if (manager == null) {
                Slog.w(TAG, "onMotionContextError: Manager reference is gone");
                return;
            }
            synchronized (manager.mLock) {
                if (manager.mClient == null) {
                    Slog.d(TAG, "Dropping error, manager is disabled/invalid");
                    return;
                }
            }
            manager.executeCallbackSafe(() ->
                    manager.mClientCallbacks.onMotionContextError(errorCode));
        }

        @Override
        @RequiresNoPermission
        public String getInterfaceHash() {
            return IMotionContextCallback.HASH;
        }

        @Override
        @RequiresNoPermission
        public int getInterfaceVersion() {
            return IMotionContextCallback.VERSION;
        }
    }
}
