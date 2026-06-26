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

package com.android.server.personalcontext;

import android.annotation.Nullable;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.RemoteException;
import android.os.UserHandle;
import android.service.personalcontext.ui.IUserInterface;
import android.service.personalcontext.ui.UserInterfaceService;
import android.text.TextUtils;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.util.ObservableServiceConnection;
import com.android.internal.util.PersistentServiceConnection;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Manages the connection to the active UserInterfaceService and handles queueing of requests
 * when the service is not yet bound or connecting.
 *
 * All operations and callbacks must be executed on the provided {@link Executor}.
 */
final class UserInterfaceConnectionManager {
    private static final String TAG = "UserInterfaceConnectionManager";

    private static final int USER_INTERFACE_MIN_CONNECTION_DURATION_MS = 5000;
    private static final int USER_INTERFACE_MAX_RECONNECT_ATTEMPTS = 5;
    private static final int USER_INTERFACE_BASE_RECONNECT_DELAY_MS = 1000;

    private final Context mContext;
    private final Executor mExecutor;

    // Access must be confined to mExecutor thread.
    private ComponentName mUserInterfaceService;
    private PersistentServiceConnection<IUserInterface> mUserInterfaceConnection;
    private IUserInterface mUserInterfaceBinder;
    private int mUserInterfaceUserId = UserHandle.USER_NULL;
    private final SparseArray<List<UserInterfaceRequest>> mQueuedRequests = new SparseArray<>();

    private final ObservableServiceConnection.Callback<IUserInterface> mConnectionCallback =
            new ObservableServiceConnection.Callback<IUserInterface>() {
                @Override
                public void onConnected(ObservableServiceConnection<IUserInterface> connection,
                        IUserInterface service) {
                    mExecutor.execute(() -> {
                        Slog.i(TAG, "UserInterfaceService connected");
                        mUserInterfaceBinder = service;
                        processQueuedRequests();
                    });
                }

                @Override
                public void onDisconnected(ObservableServiceConnection<IUserInterface> connection,
                        int reason) {
                    mExecutor.execute(() -> {
                        Slog.i(TAG, TextUtils.formatSimple(
                                "UserInterfaceService disconnected, reason: %d", reason));
                        mUserInterfaceBinder = null;
                    });
                }
            };

    interface UserInterfaceRequest {
        void run(IUserInterface binder) throws RemoteException;
    }

    UserInterfaceConnectionManager(Context context, Executor executor) {
        mContext = context;
        mExecutor = executor;
    }

    void registerUserInterfaceService(@Nullable ComponentName serviceComponent, int userId) {
        mExecutor.execute(() -> {
            unbindAndCleanupConnection();

            mUserInterfaceService = serviceComponent;
            Slog.i(TAG, TextUtils.formatSimple(
                    "Registered UserInterfaceService: %s (requested by user %d)",
                    serviceComponent, userId));

            if (serviceComponent != null) {
                bindUserInterfaceService(userId);
            }
        });
    }

    void enqueueRequest(UserInterfaceRequest request, int userId) {
        mExecutor.execute(() -> {
            final IUserInterface binder = mUserInterfaceBinder;
            if (binder != null) {
                try {
                    request.run(binder);
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to execute UserInterface request", e);
                }
                return;
            }

            if (mUserInterfaceConnection == null && mUserInterfaceService != null) {
                Slog.i(TAG, TextUtils.formatSimple(
                        "UserInterfaceService not bound, initiating binding for user %d",
                        userId));
                getOrCreateQueuedRequests(userId).add(request);
                bindUserInterfaceService(userId);
            } else if (mUserInterfaceConnection != null) {
                Slog.i(TAG, "Binding is in progress, queueing request");
                getOrCreateQueuedRequests(userId).add(request);
            } else {
                Slog.w(TAG, "Cannot queue request: UserInterfaceService is not registered");
            }
        });
    }

    void onUserStopping(int userId) {
        mExecutor.execute(() -> {
            mQueuedRequests.remove(userId);
            if (mUserInterfaceUserId == userId) {
                unbindAndCleanupConnection();
            }
        });
    }

    @Nullable
    ComponentName getRegisteredService() {
        return mUserInterfaceService;
    }

    private void unbindAndCleanupConnection() {
        if (mUserInterfaceConnection == null) {
            return;
        }
        mUserInterfaceConnection.unbind();
        mUserInterfaceConnection.removeCallback(mConnectionCallback);
        mUserInterfaceConnection = null;
        mUserInterfaceBinder = null;
        mUserInterfaceUserId = UserHandle.USER_NULL;
        mQueuedRequests.clear();
    }

    private void bindUserInterfaceService(final int userId) {
        final ComponentName serviceComponent = mUserInterfaceService;
        if (serviceComponent == null) {
            return;
        }
        mUserInterfaceUserId = userId;
        Slog.i(TAG, TextUtils.formatSimple(
                "Binding to UserInterfaceService: %s for user %d",
                serviceComponent, userId));
        final Intent intent = new Intent(UserInterfaceService.SERVICE_INTERFACE);
        intent.setComponent(serviceComponent);

        final Context userContext =
                mContext.createContextAsUser(UserHandle.of(userId), 0);
        final Handler handler = new Handler(mContext.getMainLooper());

        mUserInterfaceConnection = new PersistentServiceConnection<>(
                userContext,
                mExecutor,
                handler,
                IUserInterface.Stub::asInterface,
                intent,
                Context.BIND_AUTO_CREATE,
                USER_INTERFACE_MIN_CONNECTION_DURATION_MS,
                USER_INTERFACE_MAX_RECONNECT_ATTEMPTS,
                USER_INTERFACE_BASE_RECONNECT_DELAY_MS);

        mUserInterfaceConnection.addCallback(mConnectionCallback);
        final boolean bound = mUserInterfaceConnection.bind();
        if (!bound) {
            Slog.e(TAG, TextUtils.formatSimple(
                    "Failed to bind to UserInterfaceService: %s", serviceComponent));
            unbindAndCleanupConnection();
        }
    }

    private void processQueuedRequests() {
        if (mUserInterfaceBinder == null || mUserInterfaceUserId == UserHandle.USER_NULL) {
            return;
        }
        final List<UserInterfaceRequest> requests = mQueuedRequests.get(mUserInterfaceUserId);
        if (requests != null) {
            for (UserInterfaceRequest request : requests) {
                try {
                    request.run(mUserInterfaceBinder);
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to execute queued UserInterface request", e);
                }
            }
            requests.clear();
        }
    }

    private List<UserInterfaceRequest> getOrCreateQueuedRequests(int userId) {
        List<UserInterfaceRequest> requests = mQueuedRequests.get(userId);
        if (requests == null) {
            requests = new ArrayList<>();
            mQueuedRequests.put(userId, requests);
        }
        return requests;
    }
}
