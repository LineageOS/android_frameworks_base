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

package android.app.ondeviceintelligence;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.app.ondeviceintelligence.flags.Flags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Callback used to receive the result of a session creation request and to monitor the session's
 * lifecycle events.
 */
@SystemApi(client = SystemApi.Client.PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
public interface GatewaySessionCallback {

    /** Error code when the session is disconnected. */
    int SESSION_ERROR_DISCONNECTED = 1;

    /** Error code when the {@link ComponentName} is not available to create a session. */
    int SESSION_ERROR_NOT_AVAILABLE = 2;

    @Hide
    @IntDef(
            prefix = "SESSION_ERROR_",
            value = {SESSION_ERROR_DISCONNECTED, SESSION_ERROR_NOT_AVAILABLE})
    @Retention(RetentionPolicy.SOURCE)
    @interface SessionError {}

    /**
     * Invoked when the session has been successfully established.
     *
     * @param session The established session.
     */
    void onSessionConnected(@NonNull GatewaySession session);

    /**
     * Invoked if the platform fails to establish the session or rejects the connection, or if the
     * active remote service process terminates or crashes.
     *
     * @param errorCode The error code.
     * @param errorMessage The error message.
     */
    void onSessionError(@SessionError int errorCode, @NonNull String errorMessage);

    /** Invoked when the session is successfully closed by the service provider. */
    void onSessionClosed();
}
