/*
 * Copyright 2026 The Android Open Source Project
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

package android.view.gesture;

import android.annotation.CallbackExecutor;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemService;
import android.content.Context;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.Log;
import android.view.flags.Flags;

import com.android.internal.annotations.GuardedBy;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Manager for gesture intents, allowing subscribing to {@link GestureIntent} events and query for
 * gesture related configurations.
 *
 * <p>Use {@link Context#getSystemService(Class)} to get an instance of this manager. If the device
 * does not support gesture intents, {@code null} will be returned.
 */
@Hide
@SystemService(Context.GESTURE_INTENT_SERVICE)
public class GestureIntentManager {
    private static final String TAG = "GestureIntentManager";

    /**
     * The SystemService, which will be {@code null} on devices that do not support gesture intent.
     */
    @Nullable private final IGestureIntentManager mService;

    /** Map to keep track of listeners to unregister them properly. */
    @GuardedBy("mListeners")
    private final Map<Consumer<GestureIntent>, ListenerWrapper> mListeners = new ArrayMap<>();

    /** Map to keep track of detectors to unregister them properly. */
    @GuardedBy("mDetectors")
    private final Map<GestureIntentDetector, DetectorWrapper> mDetectors = new ArrayMap<>();

    public GestureIntentManager(@Nullable IGestureIntentManager service) {
        mService = service;
    }

    /**
     * Subscribes a listener for gesture intents.
     *
     * <p>If a {@code listener} that has already been added is provided, the previous registration
     * will be overridden by this new subscription.
     *
     * @param params The subscription parameters.
     * @param executor The executor to run the callback on.
     * @param listener The listener to subscribe.
     */
    public void addGestureIntentListener(
            @NonNull GestureIntentSubscriptionParams params,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull Consumer<GestureIntent> listener) {
        if (!Flags.enableGestureIntent()) {
            throw new UnsupportedOperationException("enableGestureIntent() is not enabled.");
        }

        if (mService == null) {
            Log.w(TAG, "addGestureIntentListener: manager is not enabled");
            return;
        }
        Objects.requireNonNull(executor, "Executor must not be null.");
        Objects.requireNonNull(listener, "Listener must not be null.");
        Objects.requireNonNull(params, "Params must not be null.");

        int requestedActions = params.getActionsBitSet();
        if (requestedActions == 0) {
            throw new IllegalArgumentException("At least one action must be requested.");
        }

        // TODO(b/493654322): create a way where the service notifies the client about changes in
        // the gesture intent support, and cache the support in the client to avoid repeated
        // IPCs during subscriptions.
        int supportedActions =
                getGestureIntentSupport().getSupportedActionsBitSet(params.getDisplayId());
        if ((requestedActions & supportedActions) == 0) {
            throw new IllegalArgumentException(
                    "None of the requested actions are supported by the device.");
        }

        ListenerWrapper wrapper;
        synchronized (mListeners) {
            wrapper = mListeners.get(listener);
            if (wrapper == null) {
                // There was no subscription with this listener. Create a new one.
                wrapper = new ListenerWrapper(listener);
                mListeners.put(listener, wrapper);
            }
        }

        if (!wrapper.update(params, executor)) {
            return;
        }

        try {
            mService.addGestureIntentListener(wrapper, params.getAidlObject());
        } catch (RemoteException e) {
            synchronized (mListeners) {
                mListeners.remove(listener);
            }
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Removes a listener that has previously been added via {@link #addGestureIntentListener()}.
     *
     * <p>If the provided listener was not added previously, this call is a no-op.
     *
     * @param listener The listener to remove.
     */
    public void removeGestureIntentListener(@NonNull Consumer<GestureIntent> listener) {
        if (!Flags.enableGestureIntent()) {
            throw new UnsupportedOperationException("enableGestureIntent() is not enabled.");
        }
        if (mService == null) {
            Log.w(TAG, "removeGestureIntentListener: manager is not enabled");
            return;
        }
        Objects.requireNonNull(listener, "Listener must not be null.");
        ListenerWrapper wrapper;
        synchronized (mListeners) {
            wrapper = mListeners.remove(listener);
        }
        if (wrapper == null) {
            return;
        }
        try {
            mService.removeGestureIntentListener(wrapper);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /** Retrieves the currently supported gesture intents. */
    @NonNull
    public GestureIntentSupport getGestureIntentSupport() {
        if (!Flags.enableGestureIntent()) {
            throw new UnsupportedOperationException("enableGestureIntent() is not enabled.");
        }
        if (mService == null) {
            Log.w(TAG, "getGestureIntentSupport: manager is not enabled");
            return new GestureIntentSupport.Builder().build();
        }

        try {
            return new GestureIntentSupport(mService.getGestureIntentSupport());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Registers a hardware detector for gesture intents.
     *
     * @param detector The detector to register.
     */
    @RequiresPermission(android.Manifest.permission.INJECT_GESTURE_INTENTS)
    public void addGestureIntentDetector(@NonNull GestureIntentDetector detector) {
        if (!Flags.enableGestureIntent()) {
            throw new UnsupportedOperationException("enableGestureIntent() is not enabled.");
        }
        if (mService == null) {
            Log.w(TAG, "addGestureIntentDetector: manager is not enabled");
            return;
        }
        Objects.requireNonNull(detector, "Detector must not be null.");

        DetectorWrapper wrapper;
        synchronized (mDetectors) {
            wrapper = mDetectors.get(detector);
            if (wrapper == null) {
                wrapper = new DetectorWrapper(detector);
                mDetectors.put(detector, wrapper);
            }
        }

        GestureIntentSupport support = Objects.requireNonNull(detector.getGestureIntentSupport());
        if (!wrapper.updateSupport(support)) {
            // No need to resend to the system service.
            return;
        }

        try {
            mService.addGestureIntentDetector(wrapper, support.getAidlObject());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Unregisters a previously registered hardware detector.
     *
     * @param detector The detector to remove.
     */
    @RequiresPermission(android.Manifest.permission.INJECT_GESTURE_INTENTS)
    public void removeGestureIntentDetector(@NonNull GestureIntentDetector detector) {
        if (!Flags.enableGestureIntent()) {
            throw new UnsupportedOperationException("enableGestureIntent() is not enabled.");
        }
        if (mService == null) {
            Log.w(TAG, "removeGestureIntentDetector: manager is not enabled");
            return;
        }
        Objects.requireNonNull(detector, "Detector must not be null.");

        IGestureIntentDetector stub;
        synchronized (mDetectors) {
            stub = mDetectors.remove(detector);
        }

        if (stub != null) {
            try {
                mService.removeGestureIntentDetector(stub);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * A wrapper that adapts a local {@link Consumer} to the IPC-friendly {@link
     * IGestureIntentListener.Stub}, allowing it to receive callbacks from the system service.
     */
    private static class ListenerWrapper extends IGestureIntentListener.Stub {
        private final Consumer<GestureIntent> mListener;

        private volatile Executor mExecutor;
        private volatile GestureIntentSubscriptionParams mParams;

        ListenerWrapper(Consumer<GestureIntent> listener) {
            mListener = listener;
        }

        /**
         * Updates the listener's parameters, and returns {@code true} if parameters that require
         * backend side update changed.
         */
        boolean update(GestureIntentSubscriptionParams params, Executor executor) {
            boolean paramsChanged = !Objects.equals(mParams, params);
            mExecutor = executor;
            mParams = params;
            return paramsChanged;
        }

        @Override
        public void onGestureIntent(AidlGestureIntent intent) {
            mExecutor.execute(() -> mListener.accept(new GestureIntent(intent)));
        }
    }

    /**
     * A wrapper that adapts a local {@link GestureIntentDetector} to the IPC-friendly {@link
     * IGestureIntentDetector.Stub}, allowing it to be registered with the system service.
     */
    private static class DetectorWrapper extends IGestureIntentDetector.Stub {
        private final GestureIntentDetector mDetector;

        private volatile GestureIntentSupport mCurrentSupport;

        // Maps the underlying Binder token of the remote listener to a local wrapper instance.
        // This ensures that the same remote listener is consistently mapped to the same
        // Consumer instance, which is critical for correctly unregistering it later.
        private final Map<IBinder, Consumer<GestureIntent>> mClientListeners = new ArrayMap<>();

        DetectorWrapper(GestureIntentDetector detector) {
            mDetector = detector;
        }

        /**
         * Updates the gesture intent support for the detector and {@code true} if the support
         * changed.
         */
        boolean updateSupport(@NonNull GestureIntentSupport support) {
            if (!Objects.equals(mCurrentSupport, support)) {
                mCurrentSupport = support;
                return true;
            }
            return false;
        }

        @Override
        public void addGestureIntentListener(
                IGestureIntentListener listener, AidlGestureIntentSubscriptionParams params) {
            Consumer<GestureIntent> wrapped;
            synchronized (mClientListeners) {
                wrapped = mClientListeners.get(listener.asBinder());
                if (wrapped == null) {
                    wrapped =
                            intent -> {
                                try {
                                    listener.onGestureIntent(intent.getAidlObject());
                                } catch (RemoteException e) {
                                    // Ignore
                                }
                            };
                    mClientListeners.put(listener.asBinder(), wrapped);
                }
            }
            mDetector.addGestureIntentListener(
                    wrapped, new GestureIntentSubscriptionParams(params));
        }

        @Override
        public void removeGestureIntentListener(IGestureIntentListener listener) {
            Consumer<GestureIntent> wrapped;
            synchronized (mClientListeners) {
                // Retrieve and remove the exact local wrapper instance that was created
                // during addGestureIntentListener so we can successfully unregister it.
                wrapped = mClientListeners.remove(listener.asBinder());
            }
            if (wrapped != null) {
                mDetector.removeGestureIntentListener(wrapped);
            }
        }
    }
}
