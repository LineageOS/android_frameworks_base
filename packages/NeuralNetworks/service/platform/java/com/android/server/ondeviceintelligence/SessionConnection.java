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

package com.android.server.ondeviceintelligence;

import android.annotation.NonNull;
import android.app.ondeviceintelligence.IGatewaySession;
import android.app.ondeviceintelligence.IGatewaySessionCallback;
import android.app.ondeviceintelligence.GatewaySessionCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.service.ondeviceintelligence.IOnDeviceIntelligenceGatewayService;
import android.service.ondeviceintelligence.IOnDeviceIntelligenceGatewayServiceCallback;
import android.service.ondeviceintelligence.OnDeviceIntelligenceGatewayService;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.infra.AndroidFuture;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.TimeUnit;

class SessionConnection {
    private static final String TAG = "SessionConnection";

    private final SessionLifecycleCallback mLifecycleCallback;
    private final ComponentName mBackendComponent;
    private final String mPackageName;
    private final IGatewaySessionCallback mClientCallback;
    private final IBinder mClientToken;
    private final Handler mHandler;
    private final GatewaySessionImpl mSessionToken;
    private IBinder mServiceBinder = null;
    private final IBinder.DeathRecipient mClientDeathRecipient;
    @GuardedBy("this")
    private boolean mClosed = false;
    private final PriorityBindingManager<RemoteGatewayBackend> mPriorityBindingManager;
    private final int mCallerUid;
    private final RemoteGatewayBackend mGatewayConnection;

    interface SessionLifecycleCallback {
        void onSessionConnected(@NonNull IBinder token, @NonNull SessionConnection connection);

        void onSessionDisconnected(@NonNull IBinder token, @NonNull SessionConnection connection);
    }

    SessionConnection(
            Context context,
            SessionLifecycleCallback lifecycleCallback,
            ComponentName backendComponent,
            IGatewaySessionCallback clientCallback,
            IBinder clientToken,
            Handler handler,
            int callerUid,
            PriorityBindingManager<RemoteGatewayBackend> priorityBindingManager) {
        mLifecycleCallback = lifecycleCallback;
        mBackendComponent = backendComponent;
        mPackageName = backendComponent.getPackageName();
        mClientCallback = clientCallback;
        mClientToken = clientToken;
        mHandler = handler;
        mSessionToken = new GatewaySessionImpl(this);
        mClientDeathRecipient = this::onClientDied;
        mCallerUid = callerUid;
        mPriorityBindingManager = priorityBindingManager;
        mPriorityBindingManager.trackJobElevated(mCallerUid);

        mGatewayConnection = new RemoteGatewayBackend(
                context, backendComponent, Context.BIND_AUTO_CREATE, handler);

        mGatewayConnection.setServiceLifecycleCallbacks(
                new ServiceConnector.ServiceLifecycleCallbacks<>() {
                    @Override
                    public void onBinderDied() {
                        onGatewayServiceDied();
                    }

                    @Override
                    public void onDisconnected(
                            @NonNull IOnDeviceIntelligenceGatewayService service) {
                        tryInvoke(
                                () ->
                                        mClientCallback.onSessionError(
                                                GatewaySessionCallback.SESSION_ERROR_DISCONNECTED,
                                                "Session disconnected"),
                                "Failed to send session disconnected callback");
                        cleanup();
                    }
                });
    }

    ComponentName getBackendComponent() {
        return mBackendComponent;
    }

    void bind() {
        try {
            mClientToken.linkToDeath(mClientDeathRecipient, 0);
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to link to client death", e);
            cleanup();
            return;
        }
        AndroidFuture<IOnDeviceIntelligenceGatewayService> future = mGatewayConnection.connect();
        var unused =
                future.whenCompleteAsync(
                (IOnDeviceIntelligenceGatewayService gateway, Throwable err) -> {
                    if (err != null || gateway == null) {
                        Slog.e(TAG, "Failed to bind to gateway service: " + mPackageName, err);
                        tryInvoke(
                                () ->
                                        mClientCallback.onSessionError(
                                                GatewaySessionCallback.SESSION_ERROR_NOT_AVAILABLE,
                                                "Failed to bind to gateway service"),
                                "Failed to send failure callback");
                        cleanup();
                    } else {
                        try {
                            gateway.getServiceDetails(createGatewayServiceCallback());
                        } catch (RemoteException e) {
                            Slog.e(TAG, "Failed to request service details from gateway", e);
                            tryInvoke(
                                    () ->
                                            mClientCallback.onSessionError(
                                                    GatewaySessionCallback
                                                            .SESSION_ERROR_NOT_AVAILABLE,
                                                    "Failed to request service details from"
                                                            + " gateway"),
                                    "Failed to send failure callback");
                            cleanup();
                        }
                    }
                },
                command -> mHandler.post(command));
    }

    private IOnDeviceIntelligenceGatewayServiceCallback.Stub createGatewayServiceCallback() {
        return new IOnDeviceIntelligenceGatewayServiceCallback.Stub() {
            @Override
            public void onServiceDetailsReceived(
                    IBinder serviceBinder, PersistableBundle serviceMetadata) {
                synchronized (SessionConnection.this) {
                    if (mClosed) {
                        return; // Session already closed, ignore service details.
                    }
                }
                mServiceBinder = serviceBinder;
                mLifecycleCallback.onSessionConnected(
                        mSessionToken.asBinder(), SessionConnection.this);
                if (!tryInvoke(
                        () ->
                                mClientCallback.onSessionConnected(
                                        mSessionToken, mServiceBinder, serviceMetadata),
                        "Failed to send session connected callback")) {
                    cleanup();
                }
            }
        };
    }

    private void onGatewayServiceDied() {
        Slog.w(TAG, "Gateway service died for session: " + mPackageName);
        tryInvoke(
                () ->
                        mClientCallback.onSessionError(
                                GatewaySessionCallback.SESSION_ERROR_DISCONNECTED,
                                "Gateway service died"),
                "Failed to send failure callback");
        cleanup();
    }

    private void onClientDied() {
        Slog.i(TAG, "Client died, cleaning up session: " + mPackageName);
        cleanup();
    }

    @FunctionalInterface
    interface ThrowingRunnable {
        void run() throws RemoteException;
    }

    private boolean tryInvoke(ThrowingRunnable runnable, String errorMessage) {
        try {
            runnable.run();
            return true;
        } catch (RemoteException e) {
            Slog.e(TAG, errorMessage, e);
            return false;
        }
    }

    /**
     * Cleans up the connection resources. By default, this does not notify the client callback of a
     * successful close lifecycle event.
     */
    void cleanup() {
        cleanup(/* notifyClosed= */ false);
    }

    /**
     * Cleans up the connection resources.
     *
     * @param notifyClosed if true, notifies the client callback that the session was closed
     *     successfully.
     */
    void cleanup(boolean notifyClosed) {
        synchronized (this) {
            if (mClosed) {
                return;
            }
            mClosed = true;
        }
        mPriorityBindingManager.untrackJobElevated(mCallerUid);
        mLifecycleCallback.onSessionDisconnected(mSessionToken.asBinder(), this);
        mGatewayConnection.unbind();
        if (notifyClosed) {
            tryInvoke(
                    () -> mClientCallback.onSessionClosed(),
                    "Failed to send session closed callback");
        }
        try {
            mClientToken.unlinkToDeath(mClientDeathRecipient, 0);
        } catch (NoSuchElementException e) {
            // Ignore
        }
    }

}

class GatewaySessionImpl extends IGatewaySession.Stub {
    private final SessionConnection mConnection;

    GatewaySessionImpl(SessionConnection connection) {
        mConnection = connection;
    }

    @Override
    public void close() {
        // Explicit client-initiated close, so we notify onSessionClosed().
        mConnection.cleanup(/* notifyClosed= */ true);
    }
}
