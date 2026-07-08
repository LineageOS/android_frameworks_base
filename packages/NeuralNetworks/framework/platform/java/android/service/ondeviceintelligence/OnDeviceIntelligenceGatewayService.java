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

package android.service.ondeviceintelligence;

import static android.app.ondeviceintelligence.flags.Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4;
import static com.android.internal.util.function.pooled.PooledLambda.obtainMessage;

import android.annotation.CallSuper;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SdkConstant;
import android.annotation.SystemApi;
import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.RemoteException;
import android.util.Slog;

import java.util.Objects;

/**
 * Abstract base class for the On-Device Intelligence Gateway Service.
 *
 * <p>This service is intended to be used only by privileged apps, such as Private Compute Core
 * (PCC) as a proxy to communicate with the OEM's custom inference service.
 *
 * <p>This service is used by the platform to bind to a gateway service that acts as a proxy for the
 * underlying custom inference service. Such a gateway service is expected to be implemented by OEMs
 * and the holding package should be granted the {@link
 * android.Manifest.permission#PROVIDE_ON_DEVICE_INTELLIGENCE} permission.
 *
 * <p>The gateway service provides a {@link IBinder} to the underlying custom inference service,
 * which is forwarded to the authorized client app that created the session, enabling IPC
 * transactions. The binder should implement the OEM's custom AIDL interface and it is expected that
 * the OEM and the client app have a prior agreement on the interface via a client-library wrapper.
 */
@SystemApi(client = SystemApi.Client.PRIVILEGED_APPS)
@FlaggedApi(FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
public abstract class OnDeviceIntelligenceGatewayService extends Service {
    private static final String TAG = OnDeviceIntelligenceGatewayService.class.getSimpleName();

    private volatile Handler mHandler;

    @CallSuper
    @Override
    public void onCreate() {
        super.onCreate();
        mHandler = new Handler(Looper.getMainLooper(), null /* callback */, true /* async */);
    }

    private Handler getHandler() {
        if (mHandler == null) {
            synchronized (this) {
                if (mHandler == null) {
                    mHandler =
                            new Handler(
                                    Looper.getMainLooper(), null /* callback */, true /* async */);
                }
            }
        }
        return mHandler;
    }

    /**
     * Key used to retrieve the service version (as a {@code long}) from the {@link
     * PersistableBundle} returned by {@link #onGetServiceMetadata()}.
     */
    public static final String KEY_SERVICE_VERSION =
            "android.service.ondeviceintelligence.key.SERVICE_VERSION";

    /** The {@link Intent} that must be declared as handled by the service. */
    @SdkConstant(SdkConstant.SdkConstantType.SERVICE_ACTION)
    public static final String SERVICE_INTERFACE =
            "android.service.ondeviceintelligence.OnDeviceIntelligenceGatewayService";

    private final IOnDeviceIntelligenceGatewayService.Stub mBinder =
            new IOnDeviceIntelligenceGatewayService.Stub() {
                @Override
                public void getServiceDetails(
                        IOnDeviceIntelligenceGatewayServiceCallback callback) {
                    Objects.requireNonNull(callback);
                    getHandler()
                            .executeOrSendMessage(
                                    obtainMessage(
                                            OnDeviceIntelligenceGatewayService::onGetServiceDetails,
                                            OnDeviceIntelligenceGatewayService.this,
                                            callback));
                }
            };

    private void onGetServiceDetails(IOnDeviceIntelligenceGatewayServiceCallback callback) {
        try {
            IBinder binder = onBindGateway();
            PersistableBundle serviceMetadata = onGetServiceMetadata();
            callback.onServiceDetailsReceived(binder, serviceMetadata);
        } catch (RemoteException e) {
            Slog.e(TAG, "Error returning service details", e);
        }
    }

    /**
     * Returns the custom Binder implementation of the AI service. OEMs must override this method to
     * return their backend's custom Binder implementation.
     *
     * <p>The returned {@link IBinder} is forwarded to the authorized client app that created the
     * session, enabling direct binder IPC transactions. The binder should implement the OEM's
     * custom AIDL interface and it is expected that the OEM and the client app have a prior
     * agreement on the interface via a client-library wrapper.
     *
     * @return the custom binder interface to the remote AI service backend.
     */
    @NonNull
    public abstract IBinder onBindGateway();

    /**
     * Returns extensible metadata associated with the gateway service binder.
     *
     * <p>OEMs must override this method to communicate capabilities or implementation versions
     * (storing the version {@code long} under {@link #KEY_SERVICE_VERSION}) to clients.
     *
     * @return the metadata bundle associated with the remote service.
     */
    @NonNull
    @SystemApi
    public abstract PersistableBundle onGetServiceMetadata();

    @Nullable
    @Override
    @Hide
    public final IBinder onBind(@Nullable Intent intent) {
        if (intent != null && SERVICE_INTERFACE.equals(intent.getAction())) {
            return mBinder.asBinder();
        }
        return null;
    }
}
