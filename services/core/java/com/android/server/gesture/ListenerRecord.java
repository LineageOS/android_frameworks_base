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

package com.android.server.gesture;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.view.gesture.GestureIntentSubscriptionParams;
import android.view.gesture.GestureIntentSupport;
import android.view.gesture.IGestureIntentListener;

import com.android.internal.annotations.GuardedBy;

import java.util.Objects;

/** Encapsulates a registered client {@link IGestureIntentListener} and its subscription params. */
final class ListenerRecord {
    private final IGestureIntentListener mListener;

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private GestureIntentSubscriptionParams mParams = null;

    ListenerRecord(@NonNull IGestureIntentListener listener) {
        mListener = Objects.requireNonNull(listener, "listener cannot be null");
    }

    /** Returns the underlying binder interface for this listener. */
    @NonNull
    IGestureIntentListener getListener() {
        return mListener;
    }

    /**
     * Checks whether this subscription is supported by a given detector capability.
     *
     * <p>A subscription is considered supported by a given {@link GestureIntentSupport} if at least
     * one of the actions the subscription is interested in is supported.
     */
    boolean isSupportedBy(@Nullable GestureIntentSupport support) {
        if (support == null) {
            return false;
        }
        GestureIntentSubscriptionParams params;
        synchronized (mLock) {
            if (mParams == null) {
                return false;
            }
            params = mParams;
        }
        int displayId = params.getDisplayId();
        int supportedActions = support.getSupportedActionsBitSet(displayId);
        return (supportedActions & params.getActionsBitSet()) != 0;
    }

    /** Updates the subscription parameters and returns {@code true} if they changed. */
    boolean updateParams(@NonNull GestureIntentSubscriptionParams params) {
        synchronized (mLock) {
            if (Objects.equals(mParams, params)) {
                return false;
            }
            mParams = params;
            return true;
        }
    }

    /** Returns the current subscription parameters. */
    @Nullable
    GestureIntentSubscriptionParams getParams() {
        synchronized (mLock) {
            return mParams;
        }
    }
}
