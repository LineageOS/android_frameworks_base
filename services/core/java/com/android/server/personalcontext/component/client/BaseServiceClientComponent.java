/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.personalcontext.component.client;
import static android.service.personalcontext.Flags.debounceComponentServiceUnbind;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.RequiresNoPermission;
import android.app.personalcontext.IOpCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.os.Trace;
import android.os.UserHandle;
import android.permission.PermissionManager;
import android.service.personalcontext.Flags;
import android.text.TextUtils;
import android.util.Log;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.OperatingModeProvider;
import com.android.server.personalcontext.component.Component;

import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Base class for component service clients.
 *
 * @param <C> type of client interface
 */
public abstract class BaseServiceClientComponent<C> implements Component {

    @VisibleForTesting
    protected static final long UNBIND_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(10);
    protected static final String TAG = "PersonalContextClient";
    private final Executor mExecutor;

    private final UserHandle mUserHandle;

    protected final Context mContext;
    private final AccessController mAccessController;
    private final ServiceInfo mServiceInfo;
    private final UUID mComponentId;
    private final Intent mServiceIntent;
    private final ComponentName mComponentName;
    private final List<RunWithScopedBinderCallback<C>> mScopedPendingCalls = new ArrayList<>();

    /**
     * True if a service binding attempt has started or the binding is active. If true, the service
     * should not be bound again and should be unbound when finished.
     */
    private boolean mBindingStarted = false;

    private Runnable mPendingUnbindRunnable;
    private Runnable mBindingTimeoutRunnable;

    private C mClient;

    private final Handler mHandler;

    private final List<IOpCallback> mActiveScopedCallbacks = new ArrayList<>();
    private final Map<UUID, OpCallback> mActiveKeepAlives = new ConcurrentHashMap<>();

    private final OperatingModeProvider mOperatingModeProvider;
    private final Injector mInjector;

    private final ServiceConnection mServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG, BaseServiceClientComponent.this + " is online");
            }

            onStarted(getServiceWrapper(binder));
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            Slog.w(TAG, BaseServiceClientComponent.this + " onServiceDisconnected");
            if (Flags.serviceClientCleanup()) {
                forceStop();
            } else {
                mExecutor.execute(() -> {
                    mBindingStarted = false;
                    mClient = null;
                });
            }
        }

        @Override
        public void onBindingDied(ComponentName name) {
            Slog.w(TAG, BaseServiceClientComponent.this + " onBindingDied");
            if (!Flags.serviceClientCleanup()) {
                return;
            }
            forceStop();
        }

        @Override
        public void onNullBinding(ComponentName name) {
            // Not expected as the IBinder is returned by the base ContextUnderstanderService class,
            // but clean up regardless.
            Slog.e(TAG, BaseServiceClientComponent.this + " onNullBinding");
            if (!Flags.serviceClientCleanup()) {
                return;
            }
            forceStop();
        }
    };

    private static class OpCallback extends IOpCallback.Stub {
        private final WeakReference<BaseServiceClientComponent> mComponent;

        private final Runnable mRunnable = () -> {
            try {
                signalCompletion();
            } catch (RemoteException e) {
                Log.d(TAG, "could not complete signal");
            }
        };

        OpCallback(BaseServiceClientComponent component) {
            mComponent = new WeakReference(component);

        }

        private Runnable getCompletionRunnable() {
            return mRunnable;
        }

        @RequiresNoPermission
        @Override
        public void signalCompletion() throws RemoteException {
            final BaseServiceClientComponent serviceClient = mComponent.get();
            if (serviceClient != null) {
                serviceClient.completeCall(this);
            }
        }
    }

    /**
     * Creates tracking for a call. Note that this must be called from within the executor.
     */
    private IOpCallback initiateCall() {
        final OpCallback callback = new OpCallback(this);
        mHandler.postDelayed(
                callback.getCompletionRunnable(), mInjector.getBinderConnectionTimeoutMs());
        mActiveScopedCallbacks.add(callback);
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.asyncTraceBegin(
                    Trace.TRACE_TAG_SYSTEM_SERVER,
                    TAG + ":" + getComponentName().getShortClassName(),
                    System.identityHashCode(callback));
        }

        return callback;
    }

    /**
     * Acquires a long-lived keep-alive lease on the service client for a given client ID, keeping
     * the service bound until the lease is closed.
     */
    public AutoCloseable acquireKeepAliveLease(@NonNull UUID clientId) {
        final OpCallback callback = new OpCallback(this);
        mActiveKeepAlives.put(clientId, callback);
        mExecutor.execute(() -> {
            // If service not already started, start it.
            start();
            // Callbacks in mActiveScopedCallbacks keep service from being unbound after calls.
            mActiveScopedCallbacks.add(callback);
            if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
                Trace.asyncTraceBegin(
                        Trace.TRACE_TAG_SYSTEM_SERVER,
                        TAG + ":" + getComponentName().getShortClassName(),
                        System.identityHashCode(callback));
            }
        });
        return () -> {
            mActiveKeepAlives.remove(clientId, callback);
            try {
                callback.signalCompletion();
            } catch (RemoteException ignored) {
            }
        };
    }

    @Override
    public void dump(@NonNull PrintWriter fout, @NonNull String prefix) {
        for (UUID clientId : mActiveKeepAlives.keySet()) {
            fout.write(
                    TextUtils.formatSimple(
                            "%s- Active keep-alive lease (clientId: %s)\n", prefix, clientId));
        }
    }

    private void completeCall(OpCallback callback) {
        mExecutor.execute(() -> {
            if (!mActiveScopedCallbacks.contains(callback)) {
                // It's already been cleaned up
                return;
            }
            if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
                Trace.asyncTraceEnd(
                        Trace.TRACE_TAG_SYSTEM_SERVER,
                        TAG + ":" + getComponentName().getShortClassName(),
                        System.identityHashCode(callback));
            }
            mHandler.removeCallbacks(callback.getCompletionRunnable());
            mActiveScopedCallbacks.remove(callback);

            // Attempt to clean up.
            stop();
        });
    }

    /** Interface to inject configuration or test dependencies. */
    @VisibleForTesting
    public interface Injector {
        /**
         * As a final safety net against memory leaks, limit the number of pending calls we queue
         * up. This is not expected to happen during normal operation as these are only accumulated
         * while the client is not connected yet.
         */
        default int getMaxPendingCalls() {
            return 50;
        }

        /** Returns timeout in milliseconds before a binding attempt is considered timed out. */
        default long getBinderConnectionTimeoutMs() {
            return TimeUnit.SECONDS.toMillis(30);
        }
    }

    protected BaseServiceClientComponent(
            Context context,
            AccessController accessController,
            UUID componentId,
            ServiceInfo serviceInfo,
            UserHandle userHandle,
            Executor executor,
            Handler handler,
            OperatingModeProvider operatingModeProvider) {
        this(
                context,
                accessController,
                componentId,
                serviceInfo,
                userHandle,
                executor,
                handler,
                operatingModeProvider,
                new Injector() {});
    }

    @VisibleForTesting
    protected BaseServiceClientComponent(
            Context context,
            AccessController accessController,
            UUID componentId,
            ServiceInfo serviceInfo,
            UserHandle userHandle,
            Executor executor,
            Handler handler,
            OperatingModeProvider operatingModeProvider,
            Injector injector) {
        mExecutor = executor;
        mContext = context;
        mAccessController = accessController;
        mServiceInfo = serviceInfo;
        mUserHandle = userHandle;
        mComponentId = componentId;
        mComponentName = new ComponentName(serviceInfo.packageName, serviceInfo.name);
        mServiceIntent = new Intent();
        mServiceIntent.setComponent(mComponentName);
        mHandler = handler;
        mOperatingModeProvider = operatingModeProvider;
        mInjector = injector;
    }

    @Override
    public UUID getComponentId() {
        return mComponentId;
    }

    public ParcelUuid getParcelComponentId() {
        return new ParcelUuid(mComponentId);
    }

    public ComponentName getComponentName() {
        return mComponentName;
    }

    public ServiceInfo getServiceInfo() {
        return mServiceInfo;
    }

    public UserHandle getUserHandle() {
        return mUserHandle;
    }

    protected final Intent getServiceIntent() {
        return mServiceIntent;
    }

    @Override
    public String toString() {
        return TextUtils.formatSimple(
                "%s{%s} -> %s",
                getClass().getSimpleName(),
                mComponentId,
                mComponentName.flattenToShortString());
    }

    protected boolean shouldCheckPermissions() {
        return mOperatingModeProvider.hasProperties(
                OperatingModeProvider.OPERATING_PROPERTY_FLAG_ENFORCE_PERMISSIONS);
    }

    protected void enforcePermissions(int pid, int uid, @AccessController.Access int accessFlags) {
        mAccessController.enforcePermissions(pid, uid,
                mOperatingModeProvider.filterAccessFlags(accessFlags));
    }

    /** Returns true if this service client has the given permission. */
    protected boolean checkPermission(String permission) {
        if (!shouldCheckPermissions()) {
            return true;
        }

        return mContext.getSystemService(PermissionManager.class)
                        .checkPackageNamePermission(
                                permission,
                                getComponentName().getPackageName(),
                                Context.DEVICE_ID_DEFAULT,
                                mUserHandle.getIdentifier())
                == PackageManager.PERMISSION_GRANTED;
    }

    protected void runWithScopedBinder(RunWithScopedBinderCallback<C> callback) {
        mExecutor.execute(() -> {
            start();

            if (mClient != null) {
                final IOpCallback opCallback = initiateCall();
                callback.run(mClient, opCallback);
            } else {
                final int maxPendingCalls = mInjector.getMaxPendingCalls();
                if (!(Flags.clientMemoryLeakFix()
                        && mScopedPendingCalls.size() >= maxPendingCalls)) {
                    mScopedPendingCalls.add(callback);
                } else {
                    Slog.w(TAG, this + " mScopedPendingCalls reached the pending call limit ("
                            + maxPendingCalls + "), ignoring callback.");
                }
            }
        });
    }

    /**
     * Returns true if this service client should allow the bound service to launch background
     * activities. Defaults to true.
     */
    protected boolean allowBackgroundActivityStarts() {
        return true;
    }

    protected final void start() {
        mExecutor.execute(() -> {
            if (mBindingStarted) return;
            mBindingStarted = true;
            mClient = null;

            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG, this + " service is starting");
            }

            try {
                final boolean bound = mContext.bindServiceAsUser(
                        mServiceIntent,
                        mServiceConnection,
                        Context.BIND_AUTO_CREATE
                                | (allowBackgroundActivityStarts()
                                        ? Context.BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS : 0),
                        mUserHandle);
                if (bound && Flags.clientMemoryLeakFix()) {
                    // Start a timeout between binding and connection to prevent a service ANR from
                    // causing a memory leak.
                    cancelBindingTimeout();
                    final long timeoutMs = mInjector.getBinderConnectionTimeoutMs();
                    mBindingTimeoutRunnable = () -> mExecutor.execute(() -> {
                        if (mBindingStarted && mClient == null) {
                            Slog.w(TAG, this + " bindServiceAsUser timed out after " + timeoutMs
                                    + "ms without onServiceConnected. Calling forceStop().");
                            forceStop();
                        }
                    });
                    mHandler.postDelayed(mBindingTimeoutRunnable, timeoutMs);
                } else if (!bound && Flags.forceStopClientUnbind()) {
                    mBindingStarted = false;
                    Slog.w(TAG,
                            TextUtils.formatSimple("Failed to bind to %s (returned false)",
                                    mComponentName));
                    forceStop();
                }
            } catch (Exception e) {
                Slog.w(TAG, "Failed to bind to " + mComponentName, e);
                mBindingStarted = false;
                if (Flags.serviceClientCleanup()) {
                    forceStop();
                }
            }
        });
    }

    protected final void onStarted(C client) {
        mExecutor.execute(() -> {
            cancelBindingTimeout();
            if (!mBindingStarted) return;
            mClient = client;

            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG, BaseServiceClientComponent.this + " is available");
            }

            try {
                for (RunWithScopedBinderCallback<C> callback : mScopedPendingCalls) {
                    final IOpCallback opCallback = initiateCall();
                    callback.run(client, opCallback);
                }
            } finally {
                mScopedPendingCalls.clear();
                stop();
            }
        });
    }

    protected final void stop() {
        mExecutor.execute(() -> {
            if (debounceComponentServiceUnbind()) {
                scheduleDebouncedUnbind();
            } else {
                performUnbind(false);
            }
        });
    }

    private void forceStop() {
        mExecutor.execute(() -> performUnbind(Flags.forceStopClientUnbind()));
    }

    private void scheduleDebouncedUnbind() {
        cancelPendingUnbind();
        mPendingUnbindRunnable = this::performScheduledUnbind;
        mHandler.postDelayed(mPendingUnbindRunnable, UNBIND_TIMEOUT_MS);
    }

    private void performScheduledUnbind() {
        mExecutor.execute(() -> performUnbind(false));
    }

    private void performUnbind(boolean force) {
        cancelBindingTimeout();
        if (force) {
            cancelPendingUnbind();
            mActiveKeepAlives.clear();

            for (IOpCallback callback : mActiveScopedCallbacks) {
                if (callback instanceof OpCallback) {
                    mHandler.removeCallbacks(((OpCallback) callback).getCompletionRunnable());
                }
                if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
                    Trace.asyncTraceEnd(
                            Trace.TRACE_TAG_SYSTEM_SERVER,
                            TAG + ":" + getComponentName().getShortClassName(),
                            System.identityHashCode(callback));
                }
            }
            mActiveScopedCallbacks.clear();
            mScopedPendingCalls.clear();
        }

        if (Flags.serviceClientCleanup()) {
            if (!force && !mActiveScopedCallbacks.isEmpty()) {
                // Calls are still running, don't clean up yet.
                return;
            }

            if (!mScopedPendingCalls.isEmpty()) {
                // If there are still pending calls, they were not executed because something
                // went wrong with the service connection, clear them to avoid memory leaks.
                Slog.w(TAG, this + " calls pending when cleaning up service connection");
                mScopedPendingCalls.clear();
            }

            if (mBindingStarted) {
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Slog.d(TAG, TextUtils.formatSimple("%s unbinding from service%s",
                            this, force ? " (forced)" : ""));
                }
                mContext.unbindService(mServiceConnection);
                mBindingStarted = false;
            }

            mClient = null;
            return;
        }

        final boolean stillRunning = !mActiveScopedCallbacks.isEmpty() || mClient == null;
        if (!force && stillRunning) {
            return;
        }
        mBindingStarted = false;
        mClient = null;
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, TextUtils.formatSimple("%s service is stopping%s",
                    this, force ? " (forced)" : ""));
        }
        mContext.unbindService(mServiceConnection);
    }

    @Override
    public void release() {
        cancelBindingTimeout();
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, this + " service is released");
        }

        if (Flags.unbindOnUnregister()) {
            if (mBindingStarted) {
                mContext.unbindService(mServiceConnection);
                mBindingStarted = false;
            }
            mClient = null;
        }
    }

    private void cancelPendingUnbind() {
        if (mPendingUnbindRunnable != null) {
            mHandler.removeCallbacks(mPendingUnbindRunnable);
            mPendingUnbindRunnable = null;
        }
    }

    private void cancelBindingTimeout() {
        if (mBindingTimeoutRunnable != null) {
            mHandler.removeCallbacks(mBindingTimeoutRunnable);
            mBindingTimeoutRunnable = null;
        }
    }

    protected abstract C getServiceWrapper(IBinder binder);

    protected final boolean isAllowed(int accessFlags) {
        return mAccessController.isClientAllowed(this,
                mOperatingModeProvider.filterAccessFlags(accessFlags));
    }

    /**
     * Callback interface for calls made on a client.
     *
     * @param <C> type of client interface
     */
    @Hide
    public interface RunWithBinderCallback<C> {
        /** Runs the callback with a connected client. */
        void run(C client);
    }

    /**
     * Callback interface for calls made on a client.
     *
     * @param <C> type of client interface
     */
    @Hide
    public interface RunWithScopedBinderCallback<C> {
        /** Runs the callback with a connected client. */
        void run(C client, IOpCallback opCallback);
    }
}
