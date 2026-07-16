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

package com.android.server.companion;

import static android.os.Process.THREAD_PRIORITY_DEFAULT;

import android.annotation.NonNull;
import android.annotation.UserIdInt;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.CompanionMessageService;
import android.companion.ICompanionMessageService;
import android.companion.IOnMessageReceivedListener;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Trace;
import android.util.Log;
import android.util.Pair;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.infra.ServiceConnector;
import com.android.server.ServiceThread;
import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.transport.CompanionTransportManager;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Dispatches messages to registered CompanionMessageService components. */
public class CompanionMessageProcessor {
    private static final String TAG = "CDM_MsgProcessor";

    private final Context mContext;
    private final CompanionMessageServiceCatalog mCatalog;
    private final CompanionTransportManager mTransportManager;
    private final AssociationStore mAssociationStore;

    private final Map<Pair<Integer, ComponentName>, CompanionMessageServiceConnector>
            mConnectorsCache = new ConcurrentHashMap<>();

    @VisibleForTesting
    int getCacheSizeForTesting() {
        return mConnectorsCache.size();
    }

    public CompanionMessageProcessor(
            Context context,
            CompanionTransportManager transportManager,
            CompanionMessageServiceCatalog catalog,
            AssociationStore associationStore) {
        mContext = context;
        mTransportManager = transportManager;
        mCatalog = catalog;
        mAssociationStore = associationStore;
    }

    /** Initializes the processor by registering transport listeners. */
    public void init() {
        for (int messageType : mCatalog.getPermittedMessageTypes()) {
            mTransportManager.addListener(
                    messageType,
                    new IOnMessageReceivedListener.Stub() {
                        @Override
                        public void onMessageReceived(int associationId, byte[] data) {
                            onMessageReceivedInternal(associationId, messageType, data);
                        }
                    });
        }
    }

    /** Evicts cached connectors for a stopped user. */
    public void onUserStopped(@UserIdInt int userId) {
        boolean evicted = mConnectorsCache.keySet().removeIf(key -> key.first == userId);
        if (evicted && Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Evicted cached connectors for userId=" + userId);
        }
    }

    /** Evicts cached connectors for a removed package. */
    public void onPackageRemoved(@UserIdInt int userId, @NonNull String packageName) {
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "onPackageRemoved() userId=" + userId + " packageName=" + packageName);
        }
        mConnectorsCache
                .keySet()
                .removeIf(
                        key ->
                                key.first == userId
                                        && key.second.getPackageName().equals(packageName));
    }

    private void onMessageReceivedInternal(int associationId, int messageType, byte[] data) {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "CDM_onMessageReceivedInternal");
        try {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(
                        TAG,
                        "onMessageReceivedInternal() associationId="
                                + associationId
                                + " messageType="
                                + messageType);
            }

            Set<ComponentName> services = mCatalog.getServicesForMessageType(messageType);

            if (services.isEmpty()) {
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Slog.d(TAG, "No services registered to receive messageType=" + messageType);
                }
                return;
            }

            for (ComponentName service : services) {
                deliverMessage(service, associationId, messageType, data);
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    private void deliverMessage(
            ComponentName service, int associationId, int messageType, byte[] data) {
        if (data == null) {
            Slog.e(TAG, "Payload is null for delivery to " + service.flattenToShortString());
            return;
        }

        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Delivering message to " + service.flattenToShortString());
        }

        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        if (association == null) {
            Slog.e(TAG, "Association not found for id=" + associationId);
            return;
        }

        int userId = association.getUserId();

        Pair<Integer, ComponentName> key = new Pair<>(userId, service);
        CompanionMessageServiceConnector connector =
                mConnectorsCache.computeIfAbsent(
                        key, k -> new CompanionMessageServiceConnector(mContext, userId, service));

        connector.postOnMessageReceived(
                associationId, messageType, Arrays.copyOf(data, data.length));
    }

    /**
     * Manages a connection (binding) to an instance of {@link CompanionMessageService} running in
     * the application process.
     */
    private static class CompanionMessageServiceConnector
            extends ServiceConnector.Impl<ICompanionMessageService> {
        private static final long AUTO_DISCONNECT_TIMEOUT_MS = 5_000; // 5 seconds

        public CompanionMessageServiceConnector(
                @NonNull Context context,
                @UserIdInt int userId,
                @NonNull ComponentName componentName) {
            super(
                    context,
                    buildIntent(componentName),
                    /* bindingFlags= */ Context.BIND_AUTO_CREATE,
                    userId,
                    /* binderAsInterface= */ null);
        }

        public void postOnMessageReceived(int associationId, int messageType, byte[] message) {
            post(
                    service -> {
                        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "CDM_deliverMessage");
                        try {
                            service.onMessageReceived(associationId, messageType, message);
                        } finally {
                            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
                        }
                    });
        }

        @Override
        protected long getAutoDisconnectTimeoutMs() {
            return AUTO_DISCONNECT_TIMEOUT_MS;
        }

        @Override
        protected ICompanionMessageService binderAsInterface(@NonNull IBinder service) {
            return ICompanionMessageService.Stub.asInterface(service);
        }

        @Override
        protected Handler getJobHandler() {
            return getServiceThread().getThreadHandler();
        }

        @NonNull
        private static Intent buildIntent(@NonNull ComponentName componentName) {
            return new Intent(CompanionMessageService.SERVICE_INTERFACE)
                    .setComponent(componentName);
        }

        @NonNull
        private static ServiceThread getServiceThread() {
            if (sServiceThread == null) {
                synchronized (CompanionMessageServiceConnector.class) {
                    if (sServiceThread == null) {
                        sServiceThread =
                                new ServiceThread(
                                        "companion-message-service-connector",
                                        THREAD_PRIORITY_DEFAULT,
                                        /* allowIo= */ false);
                        sServiceThread.start();
                    }
                }
            }
            return sServiceThread;
        }

        private static volatile ServiceThread sServiceThread;
    }
}
