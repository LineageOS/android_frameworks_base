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
import android.view.gesture.IGestureIntentListener;

import java.util.Objects;

/** Manages client {@link IGestureIntentListener} registrations. */
class ListenerRegistry extends RemoteCallbackMap<IGestureIntentListener, ListenerRecord> {

    @Override
    @NonNull
    ListenerRecord createWrapper(@NonNull IGestureIntentListener listener) {
        return new ListenerRecord(listener);
    }

    /**
     * Registers a new listener or updates its parameters.
     *
     * @return The wrapper if updated/registered, or {@code null} if unchanged.
     */
    @Nullable
    ListenerRecord registerOrUpdate(
            @NonNull IGestureIntentListener listener,
            @NonNull GestureIntentSubscriptionParams params) {
        Objects.requireNonNull(listener, "listener cannot be null");
        Objects.requireNonNull(params, "params cannot be null");

        ListenerRecord listenerRecord = getOrRegister(listener);
        if (listenerRecord == null) {
            return null;
        }
        return listenerRecord.updateParams(params) ? listenerRecord : null;
    }
}
