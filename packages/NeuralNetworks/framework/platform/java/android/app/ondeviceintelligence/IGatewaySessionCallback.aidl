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

import android.app.ondeviceintelligence.IGatewaySession;
import android.os.IBinder;
import android.os.PersistableBundle;

/**
 * Asynchronous callback used by system_server to deliver session handles to clients.
 *
 * @hide
 */
oneway interface IGatewaySessionCallback {
    /**
     * Invoked when the platform has verified permissions and successfully bound to the backend.
     *
     * @param sessionToken Platform-controlled token representing the active session.
     * @param serviceBinder Raw custom service Binder.
     * @param serviceMetadata PersistableBundle containing versioning/capability metadata from the service.
     */
    void onSessionConnected(
            in IGatewaySession sessionToken,
            in IBinder serviceBinder,
            in PersistableBundle serviceMetadata);

    /**
     * Invoked if the platform fails to establish the session or rejects the connection,
     * or if the active remote service process terminates or crashes.
     */
    void onSessionError(int errorCode, String errorMessage);

    /**
     * Invoked when the session is successfully closed by the service provider.
     */
    void onSessionClosed();
}
