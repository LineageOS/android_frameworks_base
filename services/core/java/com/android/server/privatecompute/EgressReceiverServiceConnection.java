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

package com.android.server.privatecompute;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.app.privatecompute.AssistantQueryRequest;
import android.app.privatecompute.AssistantQueryResponse;
import android.app.privatecompute.EgressReceiverService;
import android.app.privatecompute.EgressRequest;
import android.app.privatecompute.EgressResponse;
import android.app.privatecompute.IEgressCallback;
import android.app.privatecompute.IEgressReceiver;
import android.app.privatecompute.PccEgressException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.Trace;
import android.os.UserHandle;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages the connection lifecycle to the EgressReceiverService.
 *
 * Note: If multiple EgressReceiverServiceConnection implementations are defined in
 * the same package,
 * the best one will be picked using {@link PackageManager.resolveService}
 */
final class EgressReceiverServiceConnection implements ServiceConnection {
    private static final String TAG = "EgressReceiverServiceConnection";

    // Timeout for initiating a bind connection to the service.
    private static final long BIND_TIMEOUT_MS = 5000;

    // Timeout for waiting for a response from the service after dispatching a request.
    private static final long WATCHDOG_TIMEOUT_MS = 10000;

    private static final Object sActiveConnectionsLock = new Object();

    @GuardedBy("sActiveConnectionsLock")
    private static final Map<ConnectionKey, EgressReceiverServiceConnection> sActiveConnections =
            new ConcurrentHashMap<>();

    static EgressReceiverServiceConnection getOrCreateConnection(
            Context context,
            String targetPackage,
            int userId,
            PccSandboxManagerServiceImpl impl,
            AssistantQueryEgressRateLimiter rateLimiter) {
        final ConnectionKey key = new ConnectionKey(userId, targetPackage);
        synchronized (sActiveConnectionsLock) {
            return sActiveConnections.computeIfAbsent(
                    key,
                    k -> new EgressReceiverServiceConnection(
                            context, targetPackage, userId, impl, rateLimiter));
        }
    }

    @VisibleForTesting
    static void clearActiveConnections() {
        synchronized (sActiveConnectionsLock) {
            sActiveConnections.clear();
        }
    }

    private final Context mContext;
    private final String mTargetPackage;
    private int mTargetUid = android.os.Process.INVALID_UID;
    private final int mUserId;
    private final PccSandboxManagerServiceImpl mImpl;
    private final EgressValidationHelperInternal mValidationHelper;
    private final AssistantQueryEgressRateLimiter mRateLimiter;

    private final Object mConnectionLock = new Object();

    @GuardedBy("mConnectionLock")
    private IEgressReceiver mService;

    @GuardedBy("mConnectionLock")
    private boolean mBinding = false;

    private final Object mPendingRequestsLock = new Object();

    @GuardedBy("mPendingRequestsLock")
    private final Map<String, PendingRequest> mPendingRequests = new ConcurrentHashMap<>();

    private final Handler mHandler;

    private final Runnable mBindTimeoutRunnable;

    @GuardedBy("mPendingRequestsLock")
    private void updatePendingRequests(PendingRequest pendingRequest) {
        mPendingRequests.put(pendingRequest.mRequestId, pendingRequest);
    }

    static class PendingRequest {
        final EgressRequest mRequest;
        final IEgressCallback mCallback;
        final String mRequestId;
        final long mTimestamp;
        final int mCallingUid;
        final String mCallingPackage;

        PendingRequest(
                EgressRequest request,
                IEgressCallback callback,
                String requestId,
                int callingUid,
                String callingPackage) {
            mRequest = request;
            mCallback = callback;
            mRequestId = requestId;
            mTimestamp = SystemClock.elapsedRealtime();
            mCallingUid = callingUid;
            mCallingPackage = callingPackage;
        }
    }

    EgressReceiverServiceConnection(
            Context context,
            String targetPackage,
            int userId,
            PccSandboxManagerServiceImpl impl,
            AssistantQueryEgressRateLimiter rateLimiter) {
        mContext = context;
        mTargetPackage = targetPackage;
        mUserId = userId;
        mImpl = impl;
        mValidationHelper = LocalServices.getService(EgressValidationHelperInternal.class);
        mRateLimiter = rateLimiter;
        mHandler = new Handler(BackgroundThread.getHandler().getLooper());
        mBindTimeoutRunnable =
                () -> {
                    synchronized (mConnectionLock) {
                        // Connection has already been bound or unbound, ignore this timeout.
                        if (!mBinding) {
                            return;
                        }
                        Log.e(
                                TAG,
                                "Binding to egress receiver service timed out: " + mTargetPackage);
                        forceUnbindAndFailPending();
                    }
                };
    }

    void enqueueRequest(
            @NonNull EgressRequest request,
            @NonNull IEgressCallback callback,
            int callingUid) {

        final String requestId = getRequestId(request);
        if (requestId == null) {
            notifyError(callback, PccEgressException.ERROR_UNKNOWN);
            return;
        }

        final String callingPackage = mContext.getPackageManager().getNameForUid(callingUid);

        synchronized (mConnectionLock) {
            final PendingRequest pendingRequest =
                    new PendingRequest(request, callback, requestId, callingUid, callingPackage);
            if (mService != null) {
                synchronized (mPendingRequestsLock) {
                    updatePendingRequests(pendingRequest);
                }
                dispatchRequestLocked(pendingRequest);
            } else {
                if (!mBinding) {
                    initiateBindLocked(pendingRequest);
                } else {
                    synchronized (mPendingRequestsLock) {
                        updatePendingRequests(pendingRequest);
                    }
                }
            }
        }
    }

    @GuardedBy("mConnectionLock")
    private void initiateBindLocked(PendingRequest request) {
        // If we are already binding or have an active service connection, there is no need to
        // initiate a new bind.
        if (mService != null || mBinding) {
            return;
        }
        // mPendingRequests should already be empty as it is cleared on service disconnections,
        // but this is a sanity check before we initiate a new bind.
        synchronized (mPendingRequestsLock) {
            mPendingRequests.clear();
            updatePendingRequests(request);
        }
        mBinding = true;
        final Intent bindIntent = new Intent(EgressReceiverService.SERVICE_INTERFACE);
        final ComponentName component = getReceiverComponent();
        if (component == null) {
            Log.e(TAG, "Failed to resolve receiver component for: " + mTargetPackage);
            mBinding = false;
            failAllPendingOnUnableToBindLocked(
                    PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST);
            return;
        }
        bindIntent.setComponent(component);

        mHandler.postDelayed(mBindTimeoutRunnable, BIND_TIMEOUT_MS);

        // Clear calling identity to permit binding to the service across users.
        final long token = Binder.clearCallingIdentity();
        try {
            final boolean bound =
                    mContext.bindServiceAsUser(
                            bindIntent, this, Context.BIND_AUTO_CREATE, UserHandle.of(mUserId));
            if (!bound) {
                Log.e(TAG, "Failed to bind to target receiver service: " + mTargetPackage);
                mHandler.removeCallbacks(mBindTimeoutRunnable);
                mBinding = false;
                failAllPendingOnUnableToBindLocked(
                        PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST);
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @GuardedBy("mConnectionLock")
    private void dispatchRequestLocked(PendingRequest pendingRequest) {
        resetWatchdog();
        try {
            mService.requestReceived(
                    pendingRequest.mRequest,
                    new IEgressCallback.Stub() {
                        @Override
                        @RequiresNoPermission
                        public void onResult(EgressResponse response) {
                            handleResponse(pendingRequest, response, null, Binder.getCallingUid());
                        }

                        @Override
                        @RequiresNoPermission
                        public void onError(PccEgressException error) {
                            handleResponse(pendingRequest, null, error, Binder.getCallingUid());
                        }
                    });
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to route request to proxy service.", e);
            handleResponse(
                    pendingRequest,
                    null,
                    new PccEgressException(
                            PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST,
                            e.getMessage()),
                    Binder.getCallingUid());
        } finally {
            onMaybeEgressSuccess(pendingRequest);
            mRateLimiter.logSuccess(mUserId, mTargetPackage);
        }
    }

    private void onMaybeEgressSuccess(PendingRequest pendingRequest) {
        if (mValidationHelper != null && pendingRequest.mCallingPackage != null) {
            // Audit the egress request.
            mValidationHelper.onEgressSuccess(
                    mUserId,
                    pendingRequest.mCallingUid,
                    mTargetUid,
                    pendingRequest.mCallingPackage,
                    pendingRequest.mRequest);
        } else {
            Log.w(TAG, "Failed to audit egress request for requestId: "
                    + pendingRequest.mRequestId);
        }
    }

    private void handleResponse(
            @NonNull PendingRequest pendingRequest,
            @Nullable EgressResponse response,
            @Nullable PccEgressException error,
            int binderCallingUid) {
        Trace.traceBegin(
                Trace.TRACE_TAG_SYSTEM_SERVER,
                "EgressReceiverServiceConnection#handleResponse");
        try {
            handleResponseInternal(pendingRequest, response, error, binderCallingUid);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    private void handleResponseInternal(
            @NonNull PendingRequest pendingRequest,
            @Nullable EgressResponse response,
            @Nullable PccEgressException error,
            int binderCallingUid) {
        boolean shouldUnbind = false;
        boolean isValid = true;
        int targetUid;

        synchronized (mConnectionLock) {
            targetUid = mTargetUid;
            synchronized (mPendingRequestsLock) {
                if (!mPendingRequests.containsKey(pendingRequest.mRequestId)) {
                    Log.w(
                            TAG,
                            "Received late response for request "
                                    + pendingRequest.mRequestId
                                    + " after timeout. Ignoring.");
                    return;
                }

                mPendingRequests.remove(pendingRequest.mRequestId);
                shouldUnbind = mPendingRequests.isEmpty();

                if (pendingRequest.mRequest instanceof AssistantQueryRequest
                        && binderCallingUid != Process.SYSTEM_UID) {
                    if (!mImpl.isCallerDefaultAssistant(binderCallingUid, mTargetPackage)) {
                        isValid = false;
                    }
                }
            }

            if (!isValid) {
                response = null;
                error = null;
            }

            if (shouldUnbind) {
                Log.i(
                        TAG,
                        "All active requests completed. Immediately unbinding from "
                                + mTargetPackage);
                unbindLocked();
            }
        }

        onQueryResponseReceived(pendingRequest, response, error, targetUid, binderCallingUid);
    }

    private void onQueryResponseReceived(
            @NonNull PendingRequest pendingRequest,
            @Nullable EgressResponse response,
            @Nullable PccEgressException error,
            int targetUid,
            int binderCallingUid) {
        try {
            if (mValidationHelper == null || pendingRequest.mCallingPackage == null) {
                Log.w(TAG, "Failed to audit egress response for requestId: "
                        + pendingRequest.mRequestId);
            } else {
                final EgressResponse queryResponse;
                if (response != null) {
                    queryResponse = response;
                } else {
                    queryResponse =
                            new AssistantQueryResponse.Builder()
                                    .setQueryResponse("")
                                    .build();
                }
                final int destinationUid = (binderCallingUid == Process.SYSTEM_UID)
                        ? targetUid
                        : binderCallingUid;
                // Audit the egress response.
                mValidationHelper.onQueryResponseReceived(
                        mUserId,
                        pendingRequest.mCallingUid,
                        destinationUid,
                        pendingRequest.mCallingPackage,
                        pendingRequest.mRequest,
                        queryResponse);
            }
        } finally {
            if (response != null) {
                notifySuccess(pendingRequest.mCallback, response);
            } else if (error != null) {
                notifyError(pendingRequest.mCallback, error);
            } else {
                notifyError(
                        pendingRequest.mCallback,
                        new PccEgressException(PccEgressException.ERROR_UNKNOWN));
            }
        }
    }

    private final Runnable mWatchdogRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (mConnectionLock) {
                synchronized (mPendingRequestsLock) {
                    if (mPendingRequests.isEmpty()) {
                        return;
                    }
                    final long now = SystemClock.elapsedRealtime();
                    final List<String> toRemove = new ArrayList<>();
                    for (PendingRequest pending : mPendingRequests.values()) {
                        if (now - pending.mTimestamp >= WATCHDOG_TIMEOUT_MS) {
                            notifyError(
                                    pending.mCallback,
                                    PccEgressException.ERROR_NO_RESPONSE_FROM_EGRESS_SERVICE);
                            if (pending.mRequest instanceof AssistantQueryRequest) {
                                mImpl.removeSessionIdConsumed(mUserId, pending.mRequestId);
                            }
                            toRemove.add(pending.mRequestId);
                        }
                    }
                    for (String id : toRemove) {
                        mPendingRequests.remove(id);
                    }
                    if (mPendingRequests.isEmpty()) {
                        Log.i(TAG, "All requests timed out. Unbinding.");
                        unbindLocked();
                    }
                }
            }
        }
    };

    @GuardedBy("mConnectionLock")
    private void resetWatchdog() {
        mHandler.postDelayed(mWatchdogRunnable, WATCHDOG_TIMEOUT_MS);
    }

    // Forcefully unbinds from the service and fails all pending requests when the watchdog
    // times out or bind fails.
    private void forceUnbindAndFailPending() {
        synchronized (mConnectionLock) {
            failAllPendingOnUnableToBindLocked(
                    PccEgressException.ERROR_NO_RESPONSE_FROM_EGRESS_SERVICE);
            unbindLocked();
        }
    }

    @GuardedBy("mConnectionLock")
    private void failAllPendingOnUnableToBindLocked(int statusCode) {
        synchronized (mPendingRequestsLock) {
            for (PendingRequest pending : mPendingRequests.values()) {
                if (pending.mRequest instanceof AssistantQueryRequest) {
                    mImpl.removeSessionIdConsumed(mUserId, pending.mRequestId);
                }
                notifyError(pending.mCallback, statusCode);
            }
            mPendingRequests.clear();
        }
    }

    @GuardedBy("mConnectionLock")
    private void failAllPendingOnUnbindLocked(int statusCode) {
        synchronized (mPendingRequestsLock) {
            for (PendingRequest pending : mPendingRequests.values()) {
                notifyError(pending.mCallback, statusCode);
            }
            mPendingRequests.clear();
        }
    }

    @GuardedBy("mConnectionLock")
    private void unbindLocked() {
        mHandler.removeCallbacks(mWatchdogRunnable);
        mHandler.removeCallbacks(mBindTimeoutRunnable);
        try {
            mContext.unbindService(this);
        } catch (IllegalArgumentException ex) {
            // Ignore
        }
        mService = null;
        mBinding = false;
        mTargetUid = android.os.Process.INVALID_UID;
        // mPendingRequests should already be empty as it is cleared on service disconnections,
        // but this is a sanity check to ensure no requests are leaked.
        synchronized (mPendingRequestsLock) {
            mPendingRequests.clear();
        }
        synchronized (sActiveConnectionsLock) {
            sActiveConnections.remove(new ConnectionKey(mUserId, mTargetPackage));
        }
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        synchronized (mConnectionLock) {
            if (!mBinding) {
                return; // Already timed out or unbound
            }
            mHandler.removeCallbacks(mBindTimeoutRunnable);
            mBinding = false;
            Log.i(TAG, "Connected to egress receiver service: " + name);
            mService = IEgressReceiver.Stub.asInterface(service);

            mTargetUid = getTargetUid();

            // Dispatch all pending requests that were queued during binding on background thread
            BackgroundThread.getExecutor().execute(() -> {
                synchronized (mConnectionLock) {
                    if (mService == null) {
                        return;
                    }
                    synchronized (mPendingRequestsLock) {
                        for (PendingRequest pending : mPendingRequests.values()) {
                            dispatchRequestLocked(pending);
                        }
                    }
                }
            });
        }
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        BackgroundThread.getExecutor().execute(() -> {
            synchronized (mConnectionLock) {
                Log.w(TAG, "Service disconnected: " + name + ". Failing all pending requests.");
                failAllPendingOnUnbindLocked(
                        PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST);
                unbindLocked();
            }
        });
    }

    @Override
    public void onBindingDied(ComponentName name) {
        BackgroundThread.getExecutor().execute(() -> {
            synchronized (mConnectionLock) {
                Log.w(TAG, "Binding died: " + name + ". Failing all pending requests.");
                failAllPendingOnUnbindLocked(
                        PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST);
                unbindLocked();
            }
        });
    }

    @Override
    public void onNullBinding(ComponentName name) {
        BackgroundThread.getExecutor().execute(() -> {
            synchronized (mConnectionLock) {
                Log.w(TAG, "Null binding: " + name + ". Failing all pending requests.");
                failAllPendingOnUnableToBindLocked(
                        PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST);
                unbindLocked();
            }
        });
    }

    @Nullable
    private ResolveInfo resolveReceiverService() {
        final PackageManager pm = mContext.getPackageManager();
        final Intent intent = new Intent(EgressReceiverService.SERVICE_INTERFACE);
        intent.setPackage(mTargetPackage);
        return pm.resolveServiceAsUser(intent, 0, mUserId);
    }

    @Nullable
    private ComponentName getReceiverComponent() {
        final ResolveInfo ri = resolveReceiverService();
        if (ri == null || ri.serviceInfo == null) {
            return null;
        }
        return new ComponentName(mTargetPackage, ri.serviceInfo.name);
    }

    /**
     * Extracts a unique request ID (e.g., session ID) from the given EgressRequest.
     * Returns null if the request type is unsupported or if the ID is missing.
     */
    @Nullable
    private static String getRequestId(@NonNull EgressRequest request) {
        if (request instanceof AssistantQueryRequest) {
            final AssistantQueryRequest.Query query = ((AssistantQueryRequest) request).getQuery();
            return query != null ? query.getSessionId() : null;
        }
        return null;
    }

    /**
     * Helper to invoke the callback's onError method with a specific status code.
     */
    private static void notifyError(@NonNull IEgressCallback callback, int statusCode) {
        try {
            callback.onError(new PccEgressException(statusCode));
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to notify error callback", e);
        }
    }

    /**
     * Helper to invoke the callback's onError method with a pre-constructed exception.
     */
    private static void notifyError(
            @NonNull IEgressCallback callback, @NonNull PccEgressException error) {
        try {
            callback.onError(error);
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to notify error callback", e);
        }
    }

    /**
     * Helper to invoke the callback's onResult method with a successful response.
     */
    private static void notifySuccess(
            @NonNull IEgressCallback callback, @NonNull EgressResponse response) {
        try {
            callback.onResult(response);
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to notify success callback", e);
        }
    }

    /**
     * Resolves the target receiver service and retrieves its UID.
     * Returns {@link Process#INVALID_UID} if resolution fails.
     */
    private int getTargetUid() {
        final ResolveInfo ri = resolveReceiverService();
        if (ri == null || ri.serviceInfo == null) {
            Log.w(TAG, "Failed to resolve target UID for package: " + mTargetPackage);
            return Process.INVALID_UID;
        }
        return ri.serviceInfo.getUid();
    }

    private static class ConnectionKey {
        final int mUserId;
        @NonNull final String mPackageName;

        ConnectionKey(int userId, @NonNull String packageName) {
            mUserId = userId;
            mPackageName = packageName;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ConnectionKey)) return false;
            ConnectionKey that = (ConnectionKey) o;
            return mUserId == that.mUserId && mPackageName.equals(that.mPackageName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mUserId, mPackageName);
        }
    }
}
