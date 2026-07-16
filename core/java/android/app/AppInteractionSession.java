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
import android.annotation.NonNull;
import android.app.IAppInteractionSession;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.os.RemoteException;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

// TODO(b/526928327): Add on session closed listener.
// TODO(b/526928327): Add API to update the session.
/**
 * Represents an app interaction session.
 *
 * <p>The session is used to associate app interactions with a continuous context. For example, a
 * session can be used to keep track of the user consent for the lifetime of the session. Temporary
 * consent (e.g., "allow this time") persists for the lifetime of the session.
 *
 * @see AppInteractionManager#createSession
 */
@FlaggedApi(FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
public final class AppInteractionSession implements AutoCloseable {
    private final IAppInteractionSession mSession;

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
             * Called when the session request needs to approved by the user.
             *
             * <p>Applications should launch the UI for the user to allow the creation of the
             * session by calling {@link Context#startIntentSender(IntentSender, Intent, int, int,
             * int)}
             *
             * @param executor the executor to run the callback on.
             * @param callback the callback to be called when the session request needs to approved
             *     by the user.
             */
            @NonNull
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
}
