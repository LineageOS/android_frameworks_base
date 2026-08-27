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

package android.app;

import static android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED;

import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.app.IAppInteractionSession;
import android.app.IAppInteractionSessionUpdateCallback;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.Log;
import com.android.internal.annotations.GuardedBy;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Represents an app interaction session.
 *
 * <p>The session is used to associate app interactions with a continuous context. For example, a
 * session can be used to keep track of the user consent for the lifetime of the session. Developers
 * could use it to associate with relevant queries from users. For example, in a thread where a user
 * starts asking an agent to perform a task, developers could start a session and keep track of all
 * relevant actions within that session. So that if they need to access the same apps twice during
 * that thread, they don't need to ask permission twice.
 *
 * <p>The session will be automatically closed when reaching the maximum allowed lifetime. The
 * session owner will be notified of the close event via the {@link
 * AppInteractionSession.LifecycleListener#onAppInteractionSessionClosed} with {@link
 * AppInteractionSession#CLOSE_REASON_TIMEOUT}.
 *
 * @see AppInteractionManager#createSession
 */
@FlaggedApi(FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
public final class AppInteractionSession implements AutoCloseable {
    /** Unknown reason for the session to be closed. */
    public static final int CLOSE_REASON_UNKNOWN = 0;

    /** The session is closed due to timeout. */
    public static final int CLOSE_REASON_TIMEOUT = 1;

    /** The session is closed due to the caller calling {@link #close()}. */
    public static final int CLOSE_REASON_CALLER_INITIATED = 2;

    @Hide
    @IntDef(
            prefix = "CLOSE_REASON_",
            value = {
                CLOSE_REASON_UNKNOWN,
                CLOSE_REASON_TIMEOUT,
                CLOSE_REASON_CALLER_INITIATED,
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface CloseReason {}

    private static final String TAG = "AppInteractionSession";

    private final IAppInteractionSession mSession;

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final ArrayMap<LifecycleListener, Executor> mLifecycleListeners = new ArrayMap<>();

    @GuardedBy("mLock")
    private IAppInteractionLifecycleListener mRemoteLifecycleListener;

    @Hide
    AppInteractionSession(@NonNull IAppInteractionSession session) {
        mSession = Objects.requireNonNull(session);
    }

    /** Returns the {@link IAppInteractionSession} for the {@link AppInteractionSession}. */
    @Hide
    @NonNull
    public IAppInteractionSession getInterface() {
        return Objects.requireNonNull(mSession);
    }

    /**
     * Updates the session with the given {@code params}.
     *
     * @param params The parameters to update the session with.
     * @param executor The {@link Executor} on which to invoke the callback.
     * @param callback The {@link OutcomeReceiver} to receive the result of the update.
     */
    public void update(
            @NonNull UpdateParams params,
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OutcomeReceiver<Void, AppInteractionException> callback) {
        Objects.requireNonNull(params);
        Objects.requireNonNull(executor);
        Objects.requireNonNull(callback);

        try {
            mSession.update(
                    params.getAdditionalTargetPackages(),
                    params.getExtras(),
                    new IAppInteractionSessionUpdateCallback.Stub() {
                        @Override
                        public void onUpdatePending(IntentSender intentSender) {
                            params.getOnStartIntentSenderCallbackExecutor()
                                    .execute(
                                            () ->
                                                    params.getOnStartIntentSenderCallback()
                                                            .accept(intentSender));
                        }

                        @Override
                        public void onUpdated() {
                            executor.execute(() -> callback.onResult(null));
                        }

                        @Override
                        public void onError(int errorCode, String message) {
                            executor.execute(
                                    () ->
                                            callback.onError(
                                                    AppInteractionException.create(
                                                            errorCode, message)));
                        }
                    });
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Adds a listener to receive session lifecycle events.
     *
     * @param executor The {@link Executor} on which to invoke the callback.
     * @param listener The {@link LifecycleListener} to receive lifecycle events.
     */
    public void addLifecycleListener(
            @NonNull @CallbackExecutor Executor executor, @NonNull LifecycleListener listener) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(listener);

        synchronized (mLock) {
            if (mRemoteLifecycleListener == null) {
                IAppInteractionLifecycleListener newRemoteListener =
                        new IAppInteractionLifecycleListener.Stub() {
                            @Override
                            public void onClosed(int reason) {
                                if (!isValidClosedReason(reason)) {
                                    Log.w(TAG, "Invalid closed reason: " + reason);
                                    reason = CLOSE_REASON_UNKNOWN;
                                }
                                dispatchSessionClosed(reason);
                            }
                        };

                // Although we should avoid doing IPC in the lock, this is an exception because
                // we need to ensure the Add/Remove race condition is handled correctly. Given
                // that this is only going to be called once, the performance impact should be
                // minimal.
                try {
                    mSession.addLifecycleListener(newRemoteListener);
                    mRemoteLifecycleListener = newRemoteListener;
                } catch (RemoteException e) {
                    throw e.rethrowFromSystemServer();
                }
            }
            mLifecycleListeners.put(listener, executor);
        }
    }

    /**
     * Removes a previously registered session lifecycle listener.
     *
     * @param listener The {@link LifecycleListener} that should no longer receive lifecycle events.
     */
    public void removeLifecycleListener(@NonNull LifecycleListener listener) {
        Objects.requireNonNull(listener);

        synchronized (mLock) {
            if (mLifecycleListeners.remove(listener) == null) {
                return;
            }

            if (mLifecycleListeners.isEmpty() && mRemoteLifecycleListener != null) {
                try {
                    mSession.removeLifecycleListener(mRemoteLifecycleListener);
                } catch (RemoteException e) {
                    throw e.rethrowFromSystemServer();
                } finally {
                    mRemoteLifecycleListener = null;
                }
            }
        }
    }

    private void dispatchSessionClosed(@CloseReason int reason) {
        ArrayMap<LifecycleListener, Executor> listeners;
        synchronized (mLock) {
            listeners = new ArrayMap<>(mLifecycleListeners);
            mLifecycleListeners.clear();
            mRemoteLifecycleListener = null;
        }
        for (int i = 0; i < listeners.size(); i++) {
            LifecycleListener listener = listeners.keyAt(i);
            Executor executor = listeners.valueAt(i);
            executor.execute(
                    () ->
                            listener.onAppInteractionSessionClosed(
                                    AppInteractionSession.this, reason));
        }
    }

    private boolean isValidClosedReason(int reason) {
        return reason == CLOSE_REASON_CALLER_INITIATED
                || reason == CLOSE_REASON_TIMEOUT
                || reason == CLOSE_REASON_UNKNOWN;
    }

    /** Closes the session. */
    @Override
    public void close() {
        try {
            mSession.close();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Parameters to create an {@link AppInteractionSession}, provided to {@link
     * AppInteractionManager#createSession}.
     */
    public static final class CreateParams {
        private final Executor mOnStartIntentSenderCallbackExecutor;
        private final Consumer<IntentSender> mOnStartIntentSenderCallback;
        private final List<String> mTargetPackages;
        private final Bundle mExtras;

        private CreateParams(
                @NonNull Executor onStartIntentSenderCallbackExecutor,
                @NonNull Consumer<IntentSender> onStartIntentSenderCallback,
                @NonNull List<String> targetPackages,
                @NonNull Bundle extras) {
            mOnStartIntentSenderCallbackExecutor =
                    Objects.requireNonNull(onStartIntentSenderCallbackExecutor);
            mOnStartIntentSenderCallback = Objects.requireNonNull(onStartIntentSenderCallback);
            mTargetPackages = Objects.requireNonNull(targetPackages);
            mExtras = Objects.requireNonNull(extras);
        }

        /** Returns the executor to run the callback on. */
        @Hide
        @NonNull
        public Executor getOnStartIntentSenderCallbackExecutor() {
            return mOnStartIntentSenderCallbackExecutor;
        }

        /**
         * Returns the callback to be called when the session creation is pending for user approval.
         */
        @Hide
        @NonNull
        public Consumer<IntentSender> getOnStartIntentSenderCallback() {
            return mOnStartIntentSenderCallback;
        }

        /** Returns the list of target packages to create the session for. */
        @NonNull
        public List<String> getTargetPackages() {
            return mTargetPackages;
        }

        /** Returns the additional metadata for this session. */
        @NonNull
        public Bundle getExtras() {
            return mExtras;
        }

        /** Builder for {@link CreateParams}. */
        public static final class Builder {
            private Executor mOnStartIntentSenderCallbackExecutor;
            private Consumer<IntentSender> mOnStartIntentSenderCallback;
            private List<String> mTargetPackages = Collections.emptyList();
            private Bundle mExtras = Bundle.EMPTY;

            /** Constructor for {@link Builder}. */
            public Builder() {}

            /**
             * Called when the session creation needs to be approved by the user.
             *
             * <p>This callback would be called when {@link
             * AppInteractionManager#createSession(CreateParams, Executor, OutcomeReceiver)}
             * requires confirmation from the user.
             *
             * <p>Applications should launch the UI for the user to allow the creation of the
             * session by calling {@link Context#startIntentSender(IntentSender, Intent, int, int,
             * int)}.
             *
             * @param executor the executor to run the callback on.
             * @param callback the callback to be called when the session request needs to be
             *     approved by the user.
             */
            @NonNull
            @SuppressWarnings("MissingGetterMatchingBuilder")
            public Builder setOnStartIntentSenderCallback(
                    @NonNull @CallbackExecutor Executor executor,
                    @NonNull Consumer<IntentSender> callback) {
                mOnStartIntentSenderCallbackExecutor = Objects.requireNonNull(executor);
                mOnStartIntentSenderCallback = Objects.requireNonNull(callback);
                return this;
            }

            /**
             * Sets the target packages for which the app interaction session will be interacting
             * with.
             *
             * @param targetPackages The list of target packages for which the app interaction
             *     session will be interacting with.
             */
            @NonNull
            public Builder setTargetPackages(@NonNull List<String> targetPackages) {
                Objects.requireNonNull(targetPackages);
                mTargetPackages = targetPackages;
                return this;
            }

            /**
             * Sets the additional metadata for this session.
             *
             * @param extras The additional metadata for this session.
             */
            @NonNull
            public Builder setExtras(@NonNull Bundle extras) {
                Objects.requireNonNull(extras);
                mExtras = extras;
                return this;
            }

            /** Builds the {@link CreateParams}. */
            @NonNull
            public CreateParams build() {
                if (mOnStartIntentSenderCallback == null) {
                    throw new IllegalStateException("OnStartIntentSenderCallback is not set.");
                }
                if (mOnStartIntentSenderCallbackExecutor == null) {
                    throw new IllegalStateException("Executor is not set.");
                }
                if (mTargetPackages.isEmpty()) {
                    throw new IllegalStateException("Target packages are not set.");
                }
                return new CreateParams(
                        mOnStartIntentSenderCallbackExecutor,
                        mOnStartIntentSenderCallback,
                        mTargetPackages,
                        mExtras);
            }
        }
    }

    /**
     * Parameters to update an {@link AppInteractionSession}, provided to {@link
     * AppInteractionSession#update}.
     */
    public static final class UpdateParams {
        private final Executor mOnStartIntentSenderCallbackExecutor;
        private final Consumer<IntentSender> mOnStartIntentSenderCallback;
        private final List<String> mAdditionalTargetPackages;
        private final Bundle mExtras;

        private UpdateParams(
                @NonNull Executor onStartIntentSenderCallbackExecutor,
                @NonNull Consumer<IntentSender> onStartIntentSenderCallback,
                @NonNull List<String> additionalTargetPackages,
                @NonNull Bundle extras) {
            mOnStartIntentSenderCallbackExecutor =
                    Objects.requireNonNull(onStartIntentSenderCallbackExecutor);
            mOnStartIntentSenderCallback = Objects.requireNonNull(onStartIntentSenderCallback);
            mAdditionalTargetPackages = Objects.requireNonNull(additionalTargetPackages);
            mExtras = Objects.requireNonNull(extras);
        }

        /** Returns the executor to run the callback on. */
        @Hide
        @NonNull
        public Executor getOnStartIntentSenderCallbackExecutor() {
            return mOnStartIntentSenderCallbackExecutor;
        }

        /**
         * Returns the callback to be called when the session update is pending for user approval.
         */
        @Hide
        @NonNull
        public Consumer<IntentSender> getOnStartIntentSenderCallback() {
            return mOnStartIntentSenderCallback;
        }

        /** Returns the list of additional target packages to update the session for. */
        @NonNull
        public List<String> getAdditionalTargetPackages() {
            return mAdditionalTargetPackages;
        }

        /** Returns the additional metadata for this update. */
        @NonNull
        public Bundle getExtras() {
            return mExtras;
        }

        /** Builder for {@link UpdateParams}. */
        public static final class Builder {
            private Executor mOnStartIntentSenderCallbackExecutor;
            private Consumer<IntentSender> mOnStartIntentSenderCallback;
            private List<String> mAdditionalTargetPackages = Collections.emptyList();
            private Bundle mExtras = Bundle.EMPTY;

            /** Constructor for {@link Builder}. */
            public Builder() {}

            /**
             * Called when the session update needs to be approved by the user.
             *
             * <p>This callback would be called when {@link
             * AppInteractionSession#update(UpdateParams, Executor, OutcomeReceiver)} requires
             * confirmation from the user.
             *
             * <p>Applications should launch the UI for the user to allow the update of the session
             * by calling {@link Context#startIntentSender(IntentSender, Intent, int, int, int)}.
             *
             * @param executor the executor to run the callback on.
             * @param callback the callback to be called when the session request needs to be
             *     approved by the user.
             */
            @NonNull
            @SuppressWarnings("MissingGetterMatchingBuilder")
            public Builder setOnStartIntentSenderCallback(
                    @NonNull @CallbackExecutor Executor executor,
                    @NonNull Consumer<IntentSender> callback) {
                mOnStartIntentSenderCallbackExecutor = Objects.requireNonNull(executor);
                mOnStartIntentSenderCallback = Objects.requireNonNull(callback);
                return this;
            }

            /**
             * Sets the additional target packages for which the session will be interacting with.
             *
             * @param additionalTargetPackages The list of additional target packages for which the
             *     app interaction session will be interacting with.
             */
            @NonNull
            public Builder setAdditionalTargetPackages(
                    @NonNull List<String> additionalTargetPackages) {
                Objects.requireNonNull(additionalTargetPackages);
                mAdditionalTargetPackages = additionalTargetPackages;
                return this;
            }

            /**
             * Sets the additional metadata for this update.
             *
             * @param extras The additional metadata for this update.
             */
            @NonNull
            public Builder setExtras(@NonNull Bundle extras) {
                Objects.requireNonNull(extras);
                mExtras = extras;
                return this;
            }

            /** Builds the {@link UpdateParams}. */
            @NonNull
            public UpdateParams build() {
                if (mOnStartIntentSenderCallback == null) {
                    throw new IllegalStateException("OnStartIntentSenderCallback is not set.");
                }
                if (mOnStartIntentSenderCallbackExecutor == null) {
                    throw new IllegalStateException(
                            "OnStartIntentSenderCallbackExecutor is not set.");
                }
                return new UpdateParams(
                        mOnStartIntentSenderCallbackExecutor,
                        mOnStartIntentSenderCallback,
                        mAdditionalTargetPackages,
                        mExtras);
            }
        }
    }

    /** Listener for session lifecycle events. */
    public interface LifecycleListener {
        /**
         * Called when the session is closed.
         *
         * <p>A session may be closed explicitly via {@link AppInteractionSession#close()} or
         * implicitly by the system when the session reaches its maximum duration timeout.
         *
         * <p>If the session is already closed, the listener will be invoked immediately.
         *
         * @param session The session that is closed.
         * @param reason The reason why the session is closed.
         */
        default void onAppInteractionSessionClosed(
                @NonNull AppInteractionSession session, @CloseReason int reason) {}
        ;
    }
}
