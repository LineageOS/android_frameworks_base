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

package com.android.server.security.authenticationpolicy.agent;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.companion.CompanionDeviceManager;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import java.time.Clock;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

/** Encapsulates all runtime state, workers, and caches associated with a specific active user. */
final class AgentAuthUserState {
    @UserIdInt private final int mUserId;
    @Nullable private final Function<Integer, Handler> mHandlerProvider;
    @NonNull private final CompanionDeviceManager mCompanionDeviceManager;
    @NonNull private final CDMAgentMonitor.Listener mCdmListener;
    @NonNull private final AgentSessionMap mAgentSessionList;
    @NonNull private final LongSupplier mMessageValidityIntervalMsProvider;

    @Nullable private HandlerThread mHandlerThread;
    @Nullable private Handler mHandler;
    @Nullable private CDMAgentMonitor mAgentMonitor;

    /** Constructs a new {@link AgentAuthUserState} for the specified user. */
    public AgentAuthUserState(
            @UserIdInt int userId,
            @Nullable Function<Integer, Handler> handlerProvider,
            @NonNull Context context,
            @NonNull Clock clock,
            @NonNull CompanionDeviceManager companionDeviceManager,
            @NonNull CDMAgentMonitor.Listener cdmListener,
            @NonNull LongSupplier messageValidityIntervalMsProvider) {
        mUserId = userId;
        mHandlerProvider = handlerProvider;
        mCompanionDeviceManager = Objects.requireNonNull(
                companionDeviceManager, "companionDeviceManager must not be null");
        mCdmListener =
                Objects.requireNonNull(cdmListener, "cdmListener must not be null");
        mMessageValidityIntervalMsProvider =
                Objects.requireNonNull(
                        messageValidityIntervalMsProvider,
                        "messageValidityIntervalMsProvider must not be null");
        mAgentSessionList =
                new AgentSessionMap(context, clock, mMessageValidityIntervalMsProvider, userId);
    }

    /** Returns the user identifier this state is associated with. */
    @UserIdInt
    public int getUserId() {
        return mUserId;
    }

    /**
     * Returns the dedicated {@link HandlerThread} for this user, or {@code null} in test setups.
     */
    @Nullable
    public HandlerThread getHandlerThread() {
        return mHandlerThread;
    }

    /** Returns the {@link Handler} used to dispatch user-specific tasks sequentially. */
    @Nullable
    public Handler getHandler() {
        return mHandler;
    }

    /**
     * Returns the {@link AgentSessionMap} tracking active sessions and payloads for this user.
     */
    @NonNull
    public AgentSessionMap getAgentSessionList() {
        return mAgentSessionList;
    }

    /** Returns the {@link CDMAgentMonitor} for this user. */
    @Nullable
    public CDMAgentMonitor getAgentMonitor() {
        return mAgentMonitor;
    }

    /** Returns the provider for this user's message validity interval in milliseconds. */
    @NonNull
    public LongSupplier getMessageValidityIntervalMsProvider() {
        return mMessageValidityIntervalMsProvider;
    }

    /**
     * Initializes the worker thread, handler, and starts monitoring connected agents for this user.
     */
    public void start() {
        if (mHandler != null) {
            return;
        }
        if (mHandlerProvider != null) {
            mHandlerThread = null;
            mHandler = Objects.requireNonNull(mHandlerProvider.apply(mUserId),
                    "handlerProvider returned null for user " + mUserId);
        } else {
            mHandlerThread = new HandlerThread("AgentAuthService-user-" + mUserId);
            mHandlerThread.start();
            mHandler = new Handler(mHandlerThread.getLooper());
        }
        mAgentMonitor =
                new CDMAgentMonitor(mHandler, mUserId, mCompanionDeviceManager, mCdmListener);
        mAgentMonitor.start();
    }

    /**
     * Runs the {@link Consumer} immediately with this state if already on the user's looper,
     * or posts it to the handler.
     */
    public void postIfNeeded(@NonNull Consumer<AgentAuthUserState> action) {
        final Handler handler = mHandler;
        if (handler == null) {
            return;
        }
        if (Looper.myLooper() == handler.getLooper()) {
            action.accept(this);
        } else {
            handler.post(() -> action.accept(this));
        }
    }

    /**
     * Posts the {@link Consumer} to run with this state on the user's looper after the specified
     * delay.
     */
    public void postDelayed(@NonNull Consumer<AgentAuthUserState> action, long delayMillis) {
        final Handler handler = mHandler;
        if (handler == null) {
            return;
        }
        handler.postDelayed(() -> action.accept(this), delayMillis);
    }

    /** Stops monitoring, clears cached sessions, and safely shuts down the user's thread. */
    public void stop() {
        if (mAgentMonitor != null) {
            mAgentMonitor.stop();
            mAgentMonitor = null;
        }
        mAgentSessionList.clear();
        if (mHandler != null) {
            mHandler.removeCallbacksAndMessages(null);
            mHandler = null;
        }
        if (mHandlerThread != null) {
            mHandlerThread.quitSafely();
            mHandlerThread = null;
        }
    }
}
