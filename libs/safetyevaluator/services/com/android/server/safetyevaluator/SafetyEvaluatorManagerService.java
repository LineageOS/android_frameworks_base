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

package com.android.server.safetyevaluator;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.UserIdInt;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.OutcomeReceiver;
import android.os.Process;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.Slog;
import android.util.SparseArray;

import com.android.extensions.safetyevaluator.ISafetyEvaluationScope;
import com.android.extensions.safetyevaluator.ISafetyEvaluatorManager;
import com.android.extensions.safetyevaluator.ISafetyEvaluatorService;
import com.android.extensions.safetyevaluator.SafetyEvaluatorException;
import com.android.extensions.safetyevaluator.SafetyEvaluatorService;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.infra.ServiceConnector;
import com.android.internal.util.DumpUtils;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.infra.FrameworkResourcesServiceNameResolver;
import com.android.server.infra.ServiceNameResolver;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * System server host service implementation for the Safety Evaluator Framework.
 *
 * <p>Discovers the system-configured evaluator service via {@link
 * FrameworkResourcesServiceNameResolver}, manages per-user {@link ServiceConnector} IPC lifecycles
 * with scope-refcounted connection pinning, and proxies evaluation scopes to the backend evaluator
 * host using monotonically increasing primitive session IDs.
 */
public class SafetyEvaluatorManagerService extends SystemService
        implements SafetyEvaluatorManagerInternal {

    private static final String TAG = "SafetyEvaluatorManager";

    /**
     * Grace period (in milliseconds) before unbinding an idle evaluator host when active scopes
     * drop to zero.
     */
    private static final long SERVICE_IDLE_TIMEOUT_MS = 10_000; // 10 seconds

    private final Context mContext;
    private final ServiceNameResolver mServiceNameResolver;
    private final Object mServiceLock = new Object();

    private final BinderService mBinderService = new BinderService();

    /** Active per-user {@link ServiceConnector} instances managing host IPC bindings. */
    @GuardedBy("mServiceLock")
    private final SparseArray<ServiceConnector<ISafetyEvaluatorService>> mServiceConnectors =
            new SparseArray<>();

    /** Active scope session IDs tracked per user ID to enforce connection pinning. */
    @GuardedBy("mServiceLock")
    private final SparseArray<Set<Long>> mActiveScopesPerUser = new SparseArray<>();

    public SafetyEvaluatorManagerService(Context context) {
        super(context);
        mContext = context;
        mServiceNameResolver =
                new FrameworkResourcesServiceNameResolver(
                        context,
                        com.android.internal.R.string.config_defaultSafetyEvaluatorService);
        mServiceNameResolver.setOnTemporaryServiceNameChangedCallback(
                (userId, serviceName, isTemporary) -> {
                    Slog.i(
                            TAG,
                            "Service name changed for user "
                                    + userId
                                    + " -> "
                                    + serviceName
                                    + " (isTemporary="
                                    + isTemporary
                                    + ")");
                    resetServiceConnector(userId);
                });
    }

    @Override
    public void onStart() {
        Slog.i(TAG, "Starting SafetyEvaluatorManagerService");
        publishBinderService(Context.SAFETY_EVALUATOR_SERVICE, mBinderService);
        publishLocalService(SafetyEvaluatorManagerInternal.class, this);
    }

    @Override
    public void onUserStopped(@NonNull TargetUser user) {
        int userId = user.getUserIdentifier();
        resetServiceConnector(userId);
        synchronized (mServiceLock) {
            mActiveScopesPerUser.remove(userId);
        }
    }

    /**
     * Dumps service state for debugging and diagnostics via {@code dumpsys
     * safety_evaluator_manager}.
     */
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        if (!DumpUtils.checkDumpPermission(mContext, TAG, pw)) {
            return;
        }
        pw.println("SafetyEvaluatorManagerService State:");
        synchronized (mServiceLock) {
            pw.println("  Active ServiceConnectors: " + mServiceConnectors.size());
            for (int i = 0; i < mServiceConnectors.size(); i++) {
                int userId = mServiceConnectors.keyAt(i);
                pw.println(
                        "    User "
                                + userId
                                + ": "
                                + mServiceNameResolver.getServiceName(userId)
                                + " (temporary="
                                + mServiceNameResolver.isTemporary(userId)
                                + ")");
            }
            pw.println("  Active Scope Sessions:");
            for (int i = 0; i < mActiveScopesPerUser.size(); i++) {
                int userId = mActiveScopesPerUser.keyAt(i);
                Set<Long> scopes = mActiveScopesPerUser.valueAt(i);
                pw.println(
                        "    User "
                                + userId
                                + ": "
                                + (scopes != null ? scopes.size() : 0)
                                + " active scope(s)");
            }
        }
    }

    /**
     * Unbinds and resets the active {@link ServiceConnector} for a specific user ID.
     *
     * <p>Invoked when the resolved service component changes (e.g. temporary CTS override
     * set/reset).
     *
     * @param userId Target Android user ID.
     */
    private void resetServiceConnector(int userId) {
        synchronized (mServiceLock) {
            ServiceConnector<ISafetyEvaluatorService> connector = mServiceConnectors.get(userId);
            if (connector != null) {
                Slog.i(TAG, "Unbinding and resetting ServiceConnector for user " + userId);
                connector.unbind();
                mServiceConnectors.remove(userId);
            }
        }
    }

    /**
     * Resolves a service string into a concrete {@link ComponentName}.
     *
     * <p>Supports both flattened component strings ("package/class") and package-only strings
     * ("package") by querying {@link PackageManagerInternal}.
     */
    @Nullable
    private ComponentName resolveServiceComponent(@NonNull String serviceName, int userId) {
        if (serviceName.contains("/")) {
            ComponentName componentName = ComponentName.unflattenFromString(serviceName);
            if (componentName == null) {
                Slog.e(
                        TAG,
                        "Invalid component name format: '" + serviceName + "' for user " + userId);
            }
            return componentName;
        }

        PackageManagerInternal pmInternal = LocalServices.getService(PackageManagerInternal.class);
        if (pmInternal == null) {
            Slog.w(
                    TAG,
                    "PackageManagerInternal unavailable, cannot resolve package '"
                            + serviceName
                            + "' for user "
                            + userId);
            return null;
        }

        Intent intent =
                new Intent(SafetyEvaluatorService.SERVICE_INTERFACE).setPackage(serviceName);
        List<ResolveInfo> resolveInfos =
                pmInternal.queryIntentServices(
                        intent, PackageManager.MATCH_SYSTEM_ONLY, Process.SYSTEM_UID, userId);

        if (resolveInfos == null || resolveInfos.isEmpty()) {
            Slog.w(
                    TAG,
                    "No service found in package '"
                            + serviceName
                            + "' handling "
                            + SafetyEvaluatorService.SERVICE_INTERFACE
                            + " for user "
                            + userId);
            return null;
        }

        ServiceInfo serviceInfo = resolveInfos.get(0).serviceInfo;
        return new ComponentName(serviceInfo.packageName, serviceInfo.name);
    }

    /**
     * Returns or creates a {@link ServiceConnector} managing IPC bindings to the evaluator host.
     *
     * <p>Configures connection pinning such that unbind timeouts are disabled (0) while any
     * evaluation scope is active, and set to 10 seconds when active scopes drop to zero.
     *
     * @param userId Target Android user ID.
     * @return The active {@link ServiceConnector}, or {@code null} if no service is configured.
     */
    @Nullable
    private ServiceConnector<ISafetyEvaluatorService> getServiceConnector(int userId) {
        synchronized (mServiceLock) {
            ServiceConnector<ISafetyEvaluatorService> connector = mServiceConnectors.get(userId);
            if (connector != null) {
                return connector;
            }

            String serviceName = mServiceNameResolver.getServiceName(userId);
            if (TextUtils.isEmpty(serviceName)) {
                Slog.w(TAG, "No safety evaluator service component resolved for user " + userId);
                return null;
            }

            ComponentName componentName = resolveServiceComponent(serviceName, userId);
            if (componentName == null) {
                return null;
            }

            Slog.i(
                    TAG,
                    "Creating ServiceConnector for user "
                            + userId
                            + " -> "
                            + componentName.flattenToShortString());

            Intent serviceIntent =
                    new Intent(SafetyEvaluatorService.SERVICE_INTERFACE)
                            .setComponent(componentName);

            connector =
                    new ServiceConnector.Impl<ISafetyEvaluatorService>(
                            mContext,
                            serviceIntent,
                            Context.BIND_AUTO_CREATE | Context.BIND_FOREGROUND_SERVICE,
                            userId,
                            ISafetyEvaluatorService.Stub::asInterface) {
                        @Override
                        protected long getAutoDisconnectTimeoutMs() {
                            synchronized (mServiceLock) {
                                Set<Long> scopes = mActiveScopesPerUser.get(userId);
                                boolean hasActiveScopes = scopes != null && !scopes.isEmpty();
                                return hasActiveScopes ? 0 : SERVICE_IDLE_TIMEOUT_MS;
                            }
                        }
                    };

            mServiceConnectors.put(userId, connector);
            return connector;
        }
    }

    /**
     * Registers an opened evaluation scope ID under a user, pinning the {@link ServiceConnector}.
     */
    private void registerActiveScope(int userId, long scopeId) {
        synchronized (mServiceLock) {
            Set<Long> scopes = mActiveScopesPerUser.get(userId);
            if (scopes == null) {
                scopes = ConcurrentHashMap.newKeySet();
                mActiveScopesPerUser.put(userId, scopes);
            }
            scopes.add(scopeId);
            Slog.i(
                    TAG,
                    "Registered scope "
                            + Long.toHexString(scopeId)
                            + " for user "
                            + userId
                            + " (active scopes: "
                            + scopes.size()
                            + ")");
        }
    }

    /**
     * Unregisters a closed evaluation scope ID under a user, releasing connection pinning when
     * scopes reach zero.
     */
    private void unregisterActiveScope(int userId, long scopeId) {
        synchronized (mServiceLock) {
            Set<Long> scopes = mActiveScopesPerUser.get(userId);
            if (scopes != null) {
                scopes.remove(scopeId);
                Slog.i(
                        TAG,
                        "Unregistered scope "
                                + Long.toHexString(scopeId)
                                + " for user "
                                + userId
                                + " (active scopes: "
                                + scopes.size()
                                + ")");
                if (scopes.isEmpty()) {
                    mActiveScopesPerUser.remove(userId);
                }
            }
        }
    }

    /** Temporarily overrides the evaluator service component for CTS and development testing. */
    void setTemporaryService(int userId, @NonNull String componentName, int durationMs) {
        mServiceNameResolver.setTemporaryService(userId, componentName, durationMs);
    }

    /** Clears any temporary service override and restores the default component. */
    void resetTemporaryService(int userId) {
        mServiceNameResolver.resetTemporaryService(userId);
    }

    /** Returns the active (default or temporarily overridden) service component name for a user. */
    String getServiceName(int userId) {
        return mServiceNameResolver.getServiceName(userId);
    }

    /** Returns the default configured service component name from framework resources. */
    String getDefaultServiceName(int userId) {
        return mServiceNameResolver.getDefaultServiceName(userId);
    }

    /** Enables or disables the default evaluator service for a user. */
    void setDefaultServiceEnabled(int userId, boolean enabled) {
        mServiceNameResolver.setDefaultServiceEnabled(userId, enabled);
    }

    /** Checks if a temporary evaluator service override is active for a user. */
    boolean isTemporary(int userId) {
        return mServiceNameResolver.isTemporary(userId);
    }

    /** Returns the underlying Binder service implementation for unit tests. */
    @VisibleForTesting
    IBinder getBinderService() {
        return mBinderService;
    }

    /** Returns the local service implementation for unit tests. */
    @VisibleForTesting
    SafetyEvaluatorManagerInternal getLocalService() {
        return this;
    }

    private final SafetyEvaluationScopeImpl.ScopeLifecycleListener mScopeLifecycleListener =
            new SafetyEvaluationScopeImpl.ScopeLifecycleListener() {
                @Override
                public void onScopeOpened(int userId, long scopeId) {
                    registerActiveScope(userId, scopeId);
                }

                @Override
                public void onScopeClosed(int userId, long scopeId) {
                    unregisterActiveScope(userId, scopeId);
                }
            };

    /**
     * Core factory method creating and initializing a {@link SafetyEvaluationScopeImpl}.
     *
     * @param userId Target Android user ID.
     * @param callingUid Process UID of the caller.
     * @param clientToken Optional client Binder token for death monitoring.
     * @return Initialized {@link SafetyEvaluationScopeImpl}, or {@code null} if no evaluator
     *     service is configured.
     */
    @Nullable
    private SafetyEvaluationScopeImpl createScope(
            @UserIdInt int userId, int callingUid, @Nullable IBinder clientToken) {
        ServiceConnector<ISafetyEvaluatorService> connector = getServiceConnector(userId);
        if (connector == null) {
            Slog.w(TAG, "createScope rejected: no evaluator service configured for user " + userId);
            return null;
        }
        SafetyEvaluationScopeImpl scope =
                new SafetyEvaluationScopeImpl(
                        callingUid, userId, clientToken, connector, mScopeLifecycleListener);
        scope.initialize();
        return scope;
    }

    /**
     * Enforces that the caller is either a core system process or a privileged system application.
     *
     * @throws SecurityException if the caller is not privileged.
     */
    private void enforceSystemOrPrivilegedCaller(int callingUid) {
        if (UserHandle.isCore(callingUid)) {
            return;
        }
        PackageManagerInternal pmInternal = LocalServices.getService(PackageManagerInternal.class);
        if (pmInternal == null || !pmInternal.isUidPrivileged(callingUid)) {
            throw new SecurityException(
                    "Caller UID " + callingUid + " must be a privileged system app");
        }
    }

    /** External Binder service published to ServiceManager for client apps. */
    private final class BinderService extends ISafetyEvaluatorManager.Stub {
        @Nullable
        @Override
        @PermissionManuallyEnforced
        public ISafetyEvaluationScope openEvaluationScope(@Nullable IBinder clientToken) {
            if (clientToken == null) {
                Slog.w(TAG, "openEvaluationScope rejected: clientToken cannot be null");
                return null;
            }
            int callingUid = Binder.getCallingUid();
            enforceSystemOrPrivilegedCaller(callingUid);

            int userId = UserHandle.getUserId(callingUid);
            Slog.i(
                    TAG,
                    "openEvaluationScope() called: uid="
                            + callingUid
                            + " user="
                            + userId
                            + " clientToken="
                            + clientToken);
            return createScope(userId, callingUid, clientToken);
        }

        @Override
        public void onShellCommand(
                FileDescriptor in,
                FileDescriptor out,
                FileDescriptor err,
                String[] args,
                ShellCallback callback,
                ResultReceiver resultReceiver) {
            int callingUid = Binder.getCallingUid();
            if (callingUid != Process.ROOT_UID && callingUid != Process.SHELL_UID) {
                throw new SecurityException("Shell commands restricted to ROOT or SHELL UID");
            }
            new SafetyEvaluatorShellCommand(SafetyEvaluatorManagerService.this)
                    .exec(this, in, out, err, args, callback, resultReceiver);
        }
    }

    // --- SafetyEvaluatorManagerInternal implementation ---

    @Override
    public boolean isEvaluatorAvailable(@UserIdInt int userId) {
        return !TextUtils.isEmpty(mServiceNameResolver.getServiceName(userId));
    }

    @Override
    public void openEvaluationScope(
            @UserIdInt int userId,
            int callingUid,
            @Nullable CancellationSignal cancellationSignal,
            @NonNull Executor executor,
            @NonNull
                    OutcomeReceiver<SafetyEvaluationScopeInternal, SafetyEvaluatorException>
                            callback) {
        if (callback == null) {
            Slog.w(TAG, "openEvaluationScope(internal) ignored: callback is null");
            return;
        }
        if (executor == null) {
            callback.onError(
                    new SafetyEvaluatorException(
                            SafetyEvaluatorException.ERROR_INTERNAL, "executor cannot be null"));
            return;
        }
        if (cancellationSignal != null && cancellationSignal.isCanceled()) {
            executor.execute(
                    () ->
                            callback.onError(
                                    new SafetyEvaluatorException(
                                            SafetyEvaluatorException.ERROR_CANCELLED,
                                            "Scope opening was cancelled")));
            return;
        }
        Slog.i(TAG, "openEvaluationScope(internal) called: uid=" + callingUid + " user=" + userId);
        SafetyEvaluationScopeImpl scope = createScope(userId, callingUid, /* clientToken= */ null);
        if (scope == null) {
            executor.execute(
                    () ->
                            callback.onError(
                                    new SafetyEvaluatorException(
                                            SafetyEvaluatorException.ERROR_EVALUATOR_UNAVAILABLE,
                                            "No safety evaluator service configured for user "
                                                    + userId)));
            return;
        }
        if (cancellationSignal != null && cancellationSignal.isCanceled()) {
            scope.close();
            executor.execute(
                    () ->
                            callback.onError(
                                    new SafetyEvaluatorException(
                                            SafetyEvaluatorException.ERROR_CANCELLED,
                                            "Scope opening was cancelled")));
            return;
        }
        executor.execute(() -> callback.onResult(scope));
    }
}
