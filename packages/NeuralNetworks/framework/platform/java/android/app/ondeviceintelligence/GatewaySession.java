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

import static android.app.ondeviceintelligence.flags.Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import com.android.internal.annotations.VisibleForTesting;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.os.RemoteException;

/**
 * Represents an active session connection to the on-device intelligence gateway service.
 *
 * <p>This class wraps a platform token for controlling the lifecycle of the session and the {@link
 * IBinder} to the backend service. Callers should call {@link #getServiceBinder()} to retrieve the
 * binder and cast it to the backend's custom interface.
 *
 * <p>This class implements {@link AutoCloseable}. Callers MUST call {@link #close()} when the
 * session is no longer needed. Closing the session will release the platform's service binding to
 * the backend gateway service, cleaning up associated memory and system resources.
 *
 * <p>This API is intended exclusively for highly privileged system apps (such as PCC apps) that
 * have binding restrictions that prevent or limit binding to other apps and therefore rely on this
 * API to connect to gateway services via {@link
 * android.app.ondeviceintelligence.OnDeviceIntelligenceManager} system service.
 */
@SystemApi(client = SystemApi.Client.PRIVILEGED_APPS)
@FlaggedApi(FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
public final class GatewaySession implements AutoCloseable {
    private final IGatewaySession mToken;
    private final IBinder mServiceBinder;
    private final PersistableBundle mServiceMetadata;

    @VisibleForTesting
    @Hide
    public GatewaySession(
            @NonNull IGatewaySession token,
            @NonNull IBinder serviceBinder,
            @NonNull PersistableBundle serviceMetadata) {
        mToken = token;
        mServiceBinder = serviceBinder;
        mServiceMetadata = serviceMetadata;
    }

    /**
     * Returns the service binder to communicate directly with the backend. It is expected that the
     * caller has a prior agreement on the interface with the AI Gateway service provider. So, it is
     * generally appropriate to use the AI Gateway approach only when the same party (e.g. the OEM)
     * controls both ends of the communication. A typical use case is for a PCC app to use this API
     * to communicate with its OEM configured AI Gateway service.
     */
    @NonNull
    public IBinder getServiceBinder() {
        return mServiceBinder;
    }

    /**
     * Returns extensible metadata retrieved from the remote service binder provider.
     *
     * <p>Clients can inspect this bundle to determine the implementation version or supported
     * features of the custom AIDL interface exposed by the service binder. The contents of this
     * bundle are defined by the backend service implementation.
     */
    @NonNull
    public PersistableBundle getServiceMetadata() {
        return mServiceMetadata;
    }

    @Override
    public void close() {
        try {
            mToken.close();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }
}
