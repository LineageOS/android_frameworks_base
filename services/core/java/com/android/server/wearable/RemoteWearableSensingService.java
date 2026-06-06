/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.wearable;

import static android.app.privatecompute.flags.Flags.enablePccWearableSensingService;
import static android.content.Context.BIND_FOREGROUND_SERVICE;
import static android.content.Context.BIND_INCLUDE_CAPABILITIES;

import android.app.wearable.IWearableSensingCallback;
import android.app.wearable.WearableSensingManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.PersistableBundle;
import android.os.RemoteCallback;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.service.wearable.IWearableSensingService;
import android.service.wearable.WearableSensingService;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.infra.ServiceConnector;

import java.io.IOException;

/** Manages the connection to the remote wearable sensing service. */
final class RemoteWearableSensingService extends ServiceConnector.Impl<IWearableSensingService> {
    private static final String TAG =
            com.android.server.wearable.RemoteWearableSensingService.class.getSimpleName();
    private static final boolean DEBUG = false;

    static final long DEFAULT_MINIMUM_REQUIRED_UPTIME_MS = 60000;

    private final Object mSecureConnectionLock = new Object();
    private final Object mCrashStateLock = new Object();
    @GuardedBy("mCrashStateLock")
    private boolean mServiceCrashed = false;
    @GuardedBy("mCrashStateLock")
    private int mServiceCrashCount = 0;
    @GuardedBy("mCrashStateLock")
    private long mServiceConnectionTimeMs = 0;

    private volatile long mMinimumRequiredUptimeMs = DEFAULT_MINIMUM_REQUIRED_UPTIME_MS;

    // mNextSecureConnectionContext will only be non-null when we are waiting for the
    // WearableSensingService process to restart. It will be set to null after it is passed into
    // WearableSensingService.
    @GuardedBy("mSecureConnectionLock")
    private SecureWearableConnectionContext mNextSecureConnectionContext;

    @GuardedBy("mSecureConnectionLock")
    private boolean mSecureConnectionProvided = false;

    RemoteWearableSensingService(Context context, ComponentName serviceName, int userId) {
        super(
                context,
                new Intent(WearableSensingService.SERVICE_INTERFACE).setComponent(serviceName),
                BIND_FOREGROUND_SERVICE | BIND_INCLUDE_CAPABILITIES,
                userId,
                IWearableSensingService.Stub::asInterface);

        // Bind right away
        connect();
    }

    @Override
    protected long getAutoDisconnectTimeoutMs() {
        // Disable automatic unbinding.
        return -1;
    }

    /**
     * Provides a secure connection to the wearable.
     *
     * @param secureWearableConnection The secure connection to the wearable
     * @param wearableSensingCallback The callback for requests such as openFile from the
     *     WearableSensingService.
     * @param statusCallback The callback for service status
     */
    public void provideSecureConnection(
            ParcelFileDescriptor secureWearableConnection,
            IWearableSensingCallback wearableSensingCallback,
            RemoteCallback statusCallback) {
        if (DEBUG) {
            Slog.i(TAG, "#provideSecureConnection");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            sendServiceUnavailableResponse(statusCallback);
            return;
        }
        synchronized (mSecureConnectionLock) {
            if (mNextSecureConnectionContext != null) {
                // A process restart is in progress, #binderDied is about to be called. Replace
                // the previous mNextSecureConnectionContext with the current one
                Slog.i(
                        TAG,
                        "A new wearable connection is provided before the process restart triggered"
                                + " by the previous connection is complete. Discarding the previous"
                                + " connection.");
                WearableSensingManagerPerUserService.notifyStatusCallback(
                        mNextSecureConnectionContext.mStatusCallback,
                        WearableSensingManager.STATUS_CHANNEL_ERROR);
                mNextSecureConnectionContext =
                        new SecureWearableConnectionContext(
                                secureWearableConnection, wearableSensingCallback, statusCallback);
                return;
            }
            if (!mSecureConnectionProvided) {
                // no need to kill the process
                provideSecureConnectionInternal(
                        secureWearableConnection, wearableSensingCallback, statusCallback);
                mSecureConnectionProvided = true;
                return;
            }
            mNextSecureConnectionContext =
                    new SecureWearableConnectionContext(
                            secureWearableConnection, wearableSensingCallback, statusCallback);
            // Killing the process causes the binder to die. #binderDied will then be triggered
            killWearableSensingServiceProcess();
        }
    }

    public void provideConcurrentSecureConnection(
            ParcelFileDescriptor secureWearableConnection,
            PersistableBundle metadata,
            IWearableSensingCallback wearableSensingCallback,
            RemoteCallback statusCallback) {
        if (DEBUG) {
            Slog.i(TAG, "#provideConcurrentSecureConnection");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            sendServiceUnavailableResponse(statusCallback);
            return;
        }
        var unused =
                post(
                        service -> {
                            service.provideConcurrentSecureConnection(
                                    secureWearableConnection,
                                    metadata,
                                    wearableSensingCallback,
                                    statusCallback);
                            try {
                                // close the local fd after it has been sent to the
                                // WearableSensingService process
                                secureWearableConnection.close();
                            } catch (IOException ex) {
                                Slog.w(TAG, "Unable to close the local parcelFileDescriptor.", ex);
                            }
                        });
    }

    private void provideSecureConnectionInternal(
            ParcelFileDescriptor secureWearableConnection,
            IWearableSensingCallback wearableSensingCallback,
            RemoteCallback statusCallback) {
        Slog.d(TAG, "Providing secure wearable connection.");
        var unused =
                post(
                        service -> {
                            service.provideSecureConnection(
                                    secureWearableConnection,
                                    wearableSensingCallback,
                                    statusCallback);
                            try {
                                // close the local fd after it has been sent to the WSS process
                                secureWearableConnection.close();
                            } catch (IOException ex) {
                                Slog.w(TAG, "Unable to close the local parcelFileDescriptor.", ex);
                            }
                        });
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        super.onServiceConnected(name, service);
        Slog.i(TAG, "onServiceConnected");
        if (enablePccWearableSensingService()) {
            synchronized (mCrashStateLock) {
                if (DEBUG && mServiceCrashed) {
                    Slog.i(TAG, "service recovered after a recent crash");
                }
                mServiceCrashed = false;
                mServiceConnectionTimeMs = SystemClock.elapsedRealtime();
            }
        }
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        super.onServiceDisconnected(name);
        Slog.w(TAG, "onServiceDisconnected");
        if (enablePccWearableSensingService()) {
            synchronized (mCrashStateLock) {
                mServiceCrashed = true;
                mServiceCrashCount++;
                if (DEBUG) {
                    Slog.w(TAG, "Service has crashed " +  mServiceCrashCount + " times");
                }
            }
        }
    }

    @Override
    public void binderDied() {
        Slog.w(TAG, "binder died!");
        if (enablePccWearableSensingService()) {
            // Do NOT call super.binderDied() here.
            // super.binderDied() calls unbind(), which removes the BIND_AUTO_CREATE flag and
            // stops ActivityManagerService from automatically restarting the service with backoff.
            // By keeping the binding alive, we rely on AMS to handle the reconnect.
            dispatchOnBinderDied();
            cancelPendingJobs();
        } else {
            super.binderDied();

        }

        synchronized (mSecureConnectionLock) {
            if (mNextSecureConnectionContext != null) {
                // This will call #post, which will recreate the process and bind to it
                provideSecureConnectionInternal(
                        mNextSecureConnectionContext.mSecureConnection,
                        mNextSecureConnectionContext.mWearableSensingCallback,
                        mNextSecureConnectionContext.mStatusCallback);
                mNextSecureConnectionContext = null;
            } else {
                mSecureConnectionProvided = false;
                Slog.w(TAG, "Binder died but there is no secure wearable connection to provide.");
            }
        }
    }

    /** Resets the crash status. */
    public void resetCrashCount() {
        if (enablePccWearableSensingService()) {
            synchronized (mCrashStateLock) {
                mServiceCrashCount = 0;
                mServiceCrashed = false;
            }
        }
    }

    /** Sets the minimum required uptime to consider the service stable. */
    public void setMinimumRequiredUptimeMs(long minimumRequiredUptimeMs) {
        mMinimumRequiredUptimeMs = minimumRequiredUptimeMs;
    }

    /** Kills the WearableSensingService process. */
    public void killWearableSensingServiceProcess() {
        if (enablePccWearableSensingService() && fastFailRequired()) {
            return;
        }
        var unused = post(service -> service.killProcess());
    }

    /** Provides a read-only {@link ParcelFileDescriptor} to the WearableSensingService. */
    public void provideReadOnlyParcelFileDescriptor(
            ParcelFileDescriptor parcelFileDescriptor,
            PersistableBundle metadata,
            RemoteCallback callback) {
        if (DEBUG) {
            Slog.i(TAG, "Providing read-only ParcelFileDescriptor.");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            sendServiceUnavailableResponse(callback);
            return;
        }
        var unused =
                post(
                        service -> {
                            service.provideReadOnlyParcelFileDescriptor(
                                    parcelFileDescriptor, metadata, callback);
                            try {
                                // close the local fd after it has been sent to the WSS process
                                parcelFileDescriptor.close();
                            } catch (IOException ex) {
                                Slog.w(TAG, "Unable to close the local parcelFileDescriptor.", ex);
                            }
                        });
    }

    /**
     * Provides the implementation a data stream to the wearable.
     *
     * @param parcelFileDescriptor The data stream to the wearable
     * @param wearableSensingCallback The callback for requests such as openFile from the
     *     WearableSensingService.
     * @param callback The callback for service status
     */
    public void provideDataStream(
            ParcelFileDescriptor parcelFileDescriptor,
            IWearableSensingCallback wearableSensingCallback,
            RemoteCallback callback) {
        if (DEBUG) {
            Slog.i(TAG, "Providing data stream.");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            sendServiceUnavailableResponse(callback);
            return;
        }
        var unused =
                post(
                        service -> {
                            service.provideDataStream(
                                    parcelFileDescriptor, wearableSensingCallback, callback);
                            try {
                                // close the local fd after it has been sent to the WSS process
                                parcelFileDescriptor.close();
                            } catch (IOException ex) {
                                Slog.w(TAG, "Unable to close the local parcelFileDescriptor.", ex);
                            }
                        });
    }

    /**
     * Provides the implementation data.
     *
     * @param data Application configuration data to provide to the implementation.
     * @param sharedMemory The unrestricted data blob to provide to the implementation.
     * @param callback The callback for service status
     */
    public void provideData(
            PersistableBundle data, SharedMemory sharedMemory, RemoteCallback callback) {
        if (enablePccWearableSensingService() && fastFailRequired()) {
            sendServiceUnavailableResponse(callback);
            return;
        }

        if (DEBUG) {
            Slog.i(TAG, "Providing data.");
        }
        post(service -> service.provideData(data, sharedMemory, callback));
    }

    /**
     * Registers a data request observer with WearableSensingService.
     *
     * @param dataType The data type to listen to. Values are defined by the application that
     *     implements WearableSensingService.
     * @param dataRequestCallback The observer to send data requests to.
     * @param dataRequestObserverId The unique ID for the data request observer. It will be used for
     *     unregistering the observer.
     * @param packageName The package name of the app that will receive the data requests.
     * @param statusCallback The callback for status of the method call.
     */
    public void registerDataRequestObserver(
            int dataType,
            RemoteCallback dataRequestCallback,
            int dataRequestObserverId,
            String packageName,
            RemoteCallback statusCallback) {
        if (DEBUG) {
            Slog.i(TAG, "Registering data request observer.");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            sendServiceUnavailableResponse(statusCallback);
            return;
        }
        var unused =
                post(
                        service ->
                                service.registerDataRequestObserver(
                                        dataType,
                                        dataRequestCallback,
                                        dataRequestObserverId,
                                        packageName,
                                        statusCallback));
    }

    /**
     * Unregisters a previously registered data request observer.
     *
     * @param dataType The data type the observer was registered against.
     * @param dataRequestObserverId The unique ID of the observer to unregister.
     * @param packageName The package name of the app that will receive requests sent to the
     *     observer.
     * @param statusCallback The callback for status of the method call.
     */
    public void unregisterDataRequestObserver(
            int dataType,
            int dataRequestObserverId,
            String packageName,
            RemoteCallback statusCallback) {
        if (DEBUG) {
            Slog.i(TAG, "Unregistering data request observer.");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            sendServiceUnavailableResponse(statusCallback);
            return;
        }
        var unused =
                post(
                        service ->
                                service.unregisterDataRequestObserver(
                                        dataType,
                                        dataRequestObserverId,
                                        packageName,
                                        statusCallback));
    }

    /**
     * Request the wearable to start hotword recognition.
     *
     * @param wearableHotwordCallback The callback to send hotword audio data and format to.
     * @param statusCallback The callback for service status.
     */
    public void startHotwordRecognition(
            RemoteCallback wearableHotwordCallback, RemoteCallback statusCallback) {
        if (DEBUG) {
            Slog.i(TAG, "Starting to listen for hotword.");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            sendServiceUnavailableResponse(statusCallback);
            return;
        }
        var unused =
                post(
                        service ->
                                service.startHotwordRecognition(
                                        wearableHotwordCallback, statusCallback));
    }

    /**
     * Request the wearable to stop hotword recognition.
     *
     * @param statusCallback The callback for service status.
     */
    public void stopHotwordRecognition(RemoteCallback statusCallback) {
        if (DEBUG) {
            Slog.i(TAG, "Stopping hotword recognition.");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            sendServiceUnavailableResponse(statusCallback);
            return;
        }
        var unused = post(service -> service.stopHotwordRecognition(statusCallback));
    }

    /**
     * Signals to the {@link WearableSensingService} that hotword audio data is accepted by the
     * {@link android.service.voice.HotwordDetectionService} as valid hotword.
     */
    public void onValidatedByHotwordDetectionService() {
        if (DEBUG) {
            Slog.i(TAG, "Requesting hotword audio data egress.");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            return;
        }
        var unused = post(service -> service.onValidatedByHotwordDetectionService());
    }

    /** Stops the active hotword audio stream from the wearable. */
    public void stopActiveHotwordAudio() {
        if (DEBUG) {
            Slog.i(TAG, "Stopping hotword audio.");
        }
        if (enablePccWearableSensingService() && fastFailRequired()) {
            return;
        }
        var unused = post(service -> service.stopActiveHotwordAudio());
    }

    /**
     * Sends a service unavailable error message to the callback.
     */
    private void sendServiceUnavailableResponse(RemoteCallback callback) {
        if (DEBUG) {
            final long uptimeMs;
            synchronized (mCrashStateLock) {
                uptimeMs = upTimeMsLocked();
            }
            Slog.w(TAG, "Service has recently crashed and has not yet recovered (uptime= "
                    + Math.round(uptimeMs / 1000f)
                    + "seconds) dropping this request.");
        }
        Bundle result = new Bundle();
        result.putInt(WearableSensingManager.STATUS_RESPONSE_BUNDLE_KEY,
                WearableSensingManager.STATUS_SERVICE_UNAVAILABLE);
        callback.sendResult(result);
    }

    /**
     * Returns true if recent service instability has been detected. During this state requests
     * will not be queued up and an error is immediately sent back to the caller.
     * If the service should recover and remain up for a sufficient period of time it is presumed
     * to be stable again and can resume receiving requests.
     */
    private boolean fastFailRequired() {
        synchronized (mCrashStateLock) {
            if (mServiceCrashCount == 0) {
                // The service has not recently crashed, it is presumed to be stable.
                return false;
            }
            if (mServiceCrashed) {
                // The service is currently crashed and yet to recover.
                return true;
            }
            if (upTimeMsLocked() >= mMinimumRequiredUptimeMs) {
                // Service has proven stability, reset the crash count
                // so future connections/requests don't require this check.
                mServiceCrashCount = 0;
                return false;
            }
            return true;
        }
    }

    @GuardedBy("mCrashStateLock")
    private long upTimeMsLocked() {
        if (mServiceCrashed) {
            return 0;
        }
        return SystemClock.elapsedRealtime() - mServiceConnectionTimeMs;
    }

    private static class SecureWearableConnectionContext {
        final ParcelFileDescriptor mSecureConnection;
        final IWearableSensingCallback mWearableSensingCallback;
        final RemoteCallback mStatusCallback;

        SecureWearableConnectionContext(
                ParcelFileDescriptor secureWearableConnection,
                IWearableSensingCallback wearableSensingCallback,
                RemoteCallback statusCallback) {
            mSecureConnection = secureWearableConnection;
            mWearableSensingCallback = wearableSensingCallback;
            mStatusCallback = statusCallback;
        }
    }
}
