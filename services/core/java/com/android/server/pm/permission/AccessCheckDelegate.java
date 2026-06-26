/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.pm.permission;

import static android.os.Process.INVALID_UID;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.AppOpsManager;
import android.app.AppOpsManager.AttributionFlags;
import android.app.AppOpsManagerInternal.CheckOpsDelegate;
import android.app.SyncNotedAppOp;
import android.content.AttributionSource;
import android.content.pm.PackageManagerInternal;
import android.os.Binder;
import android.os.IBinder;
import android.os.Process;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseIntArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.function.DodecFunction;
import com.android.internal.util.function.HexConsumer;
import com.android.internal.util.function.HexFunction;
import com.android.internal.util.function.NonaFunction;
import com.android.internal.util.function.QuadFunction;
import com.android.internal.util.function.TriFunction;
import com.android.internal.util.function.UndecFunction;
import com.android.server.LocalServices;
import com.android.server.accessibility.Flags;
import com.android.server.pm.PackageManagerService;
import com.android.server.pm.PackageMetrics;
import com.android.server.pm.permission.PermissionManagerServiceInternal.CheckPermissionDelegate;

import java.util.List;
import java.util.Map;

/**
 * Interface to intercept incoming parameters and outgoing results to permission and appop checks
 */
public interface AccessCheckDelegate extends CheckPermissionDelegate, CheckOpsDelegate {

    /**
     * Assigns the package whose permissions are delegated the state of Shell's permissions.
     *
     * @param delegateUid the UID whose permissions are delegated to shell
     * @param packageName the name of the package whose permissions are delegated to shell
     * @param permissions the set of permissions to delegate to shell. If null then all
     *                    permission will be delegated
     */
    void setShellPermissionDelegate(int delegateUid, @NonNull String packageName,
            @Nullable String[] permissions);

    /**
     * Removes the assigned Shell permission delegate for a specific UID.
     *
     * @param uid the UID whose shell permission delegation should be removed
     */
    void removeShellPermissionDelegate(int uid);

    /**
     * @param uid the UID whose shell permission delegation to get
     * @return a list of permissions delegated to Shell's permission state
     */
    @NonNull
    List<String> getDelegatedPermissionNames(int uid);

    /**
     * @return whether there exists a Shell permission delegate
     */
    boolean hasShellPermissionDelegate();

    /**
     * @param uid the UID to check
     * @return whether the UID's permissions are delegated to Shell's and the owner of overrides
     */
    boolean isDelegateAndOwnerUid(int uid);

    /**
     * @param uid the UID to check
     * @param packageName the package to check
     * @return whether the UID and package combination's permissions are delegated to Shell's
     * permissions
     */
    boolean isDelegatePackage(int uid, @NonNull String packageName);

    /**
     * Adds permission to be overridden to the given state.
     *
     * @param ownerUid the UID of the app who assigned the permission override
     * @param uid The UID of the app whose permission will be overridden
     * @param permission The permission whose state will be overridden
     * @param result The state to override the permission to
     */
    void addOverridePermissionState(int ownerUid, int uid, @NonNull String permission,
            int result);

    /**
     * Removes overridden permission. UiAutomation must be connected to root user.
     *
     * @param uid The UID of the app whose permission is overridden
     * @param permission The permission whose state will no longer be overridden
     */
    @Hide
    void removeOverridePermissionState(int uid, @NonNull String permission);

    /**
     * Clears all overridden permissions for the given UID.
     *
     * @param uid The UID of the app whose permissions will no longer be overridden
     */
    void clearOverridePermissionStates(int uid);

    /**
     * Clears overridden permissions granted by the specified owner UID.
     *
     * @param ownerUid The UID of the instrumentation session that granted the overrides.
     */
    void clearAllOverridePermissionStates(int ownerUid);

    /**
     * @return whether there exists any permission overrides
     */
    boolean hasOverriddenPermissions();

    /**
     * @return whether there exists permissions delegated to Shell's permissions or overridden
     */
    boolean hasDelegateOrOverrides();

    class AccessCheckDelegateImpl implements AccessCheckDelegate {
        public static final String SHELL_PKG = "com.android.shell";
        private static final String TAG = "AccessCheckDelegate";

        private final Object mLock = new Object();

        @Nullable
        @GuardedBy("mLock")
        private SparseArray<ArrayMap<String, Integer>> mOverridePermissionStates;

        private static class ShellDelegate {
            @NonNull
            final String mPackageName;
            @Nullable
            final String[] mPermissions;
            final boolean mAllPermissions;

            ShellDelegate(@NonNull String packageName, @Nullable String[] permissions) {
                mPackageName = packageName;
                mPermissions = permissions;
                mAllPermissions = permissions == null;
            }
        }

        /** Maps the owner UID (instrumentation/shell) to its delegate session state. */
        @GuardedBy("mLock")
        private final SparseArray<ShellDelegate> mShellPermissionDelegates = new SparseArray<>();

        /**
         * Maps the target app UID to the owner UID (instrumentation) that granted
         * its overrides.
         */
        @GuardedBy("mLock")
        private final SparseIntArray mOwnerUids = new SparseIntArray();

        @Override
        public void setShellPermissionDelegate(int uid, @NonNull String packageName,
                @Nullable String[] permissions) {
            synchronized (mLock) {
                mShellPermissionDelegates.put(uid, new ShellDelegate(packageName, permissions));
            }
            PackageManagerService.invalidatePackageInfoCache(
                    PackageMetrics.INVALIDATION_REASON_SET_SHELL_PERMISSION_DELEGATE);
        }

        /**
         * Removes the assigned Shell permission delegate for a specific UID.
         */
        @Override
        public void removeShellPermissionDelegate(int uid) {
            synchronized (mLock) {
                mShellPermissionDelegates.remove(uid);
            }
            PackageManagerService.invalidatePackageInfoCache(
                    PackageMetrics.INVALIDATION_REASON_REMOVE_SHELL_PERMISSION_DELEGATE);
        }

        @Override
        public void addOverridePermissionState(int ownerUid, int uid, @NonNull String permission,
                int state) {
            synchronized (mLock) {
                int currentOwner = mOwnerUids.get(uid, INVALID_UID);
                if (currentOwner != ownerUid) {
                    if (currentOwner != INVALID_UID) {
                        Slog.w(TAG, "Rejecting override request from " + ownerUid
                                + " for UID " + uid + " (already overridden by " + currentOwner
                                + ")");
                        return;
                    }
                    mOwnerUids.put(uid, ownerUid);
                }
                if (mOverridePermissionStates == null) {
                    mOverridePermissionStates = new SparseArray<>();
                }

                int uidIdx = mOverridePermissionStates.indexOfKey(uid);
                ArrayMap<String, Integer> perUidOverrides;
                if (uidIdx < 0) {
                    perUidOverrides = new ArrayMap<>();
                    mOverridePermissionStates.put(uid, perUidOverrides);
                } else {
                    perUidOverrides = mOverridePermissionStates.valueAt(uidIdx);
                }

                perUidOverrides.put(permission, state);
            }
            PackageManagerService.invalidatePackageInfoCache(
                    PackageMetrics.INVALIDATION_REASON_ADD_OVERRIDE_PERMISSION_STATE);
        }

        @Override
        public void removeOverridePermissionState(int uid, @NonNull String permission) {
            synchronized (mLock) {
                if (mOverridePermissionStates == null) {
                    return;
                }

                ArrayMap<String, Integer> perUidOverrides = mOverridePermissionStates.get(uid);

                if (perUidOverrides == null) {
                    return;
                }

                perUidOverrides.remove(permission);

                if (perUidOverrides.isEmpty()) {
                    mOverridePermissionStates.remove(uid);
                    mOwnerUids.delete(uid);
                }
                if (mOverridePermissionStates.size() == 0) {
                    mOverridePermissionStates = null;
                }
            }
            PackageManagerService.invalidatePackageInfoCache(
                    PackageMetrics.INVALIDATION_REASON_REMOVE_OVERRIDE_PERMISSION_STATE);
        }

        @Override
        public void clearOverridePermissionStates(int uid) {
            synchronized (mLock) {
                if (mOverridePermissionStates == null) {
                    return;
                }

                mOverridePermissionStates.remove(uid);
                mOwnerUids.delete(uid);

                if (mOverridePermissionStates.size() == 0) {
                    mOverridePermissionStates = null;
                }
            }
            PackageManagerService.invalidatePackageInfoCache(
                    PackageMetrics.INVALIDATION_REASON_CLEAR_OVERRIDE_PERMISSION_STATE);
        }

        @Override
        public void clearAllOverridePermissionStates(int ownerUid) {
            synchronized (mLock) {
                if (!Flags.enableConcurrentUiAutomation()) {
                    mOverridePermissionStates = null;
                    mOwnerUids.clear();
                } else {
                    if (mOverridePermissionStates == null) {
                        return;
                    }
                    for (int i = mOwnerUids.size() - 1; i >= 0; i--) {
                        if (mOwnerUids.valueAt(i) == ownerUid) {
                            int uid = mOwnerUids.keyAt(i);
                            mOverridePermissionStates.remove(uid);
                            mOwnerUids.removeAt(i);
                        }
                    }
                    if (mOverridePermissionStates.size() == 0) {
                        mOverridePermissionStates = null;
                    }
                }
            }
            PackageManagerService.invalidatePackageInfoCache(
                    PackageMetrics.INVALIDATION_REASON_CLEAR_ALL_OVERRIDE_PERMISSION_STATE);
        }

        @Override
        public List<String> getDelegatedPermissionNames(int uid) {
            synchronized (mLock) {
                ShellDelegate delegate = mShellPermissionDelegates.get(uid);
                return delegate == null || delegate.mPermissions == null
                        ? null : List.of(delegate.mPermissions);
            }
        }

        @Override
        public boolean hasShellPermissionDelegate() {
            synchronized (mLock) {
                return mShellPermissionDelegates.size() > 0;
            }
        }

        @Override
        public boolean isDelegatePackage(int uid, @NonNull String packageName) {
            synchronized (mLock) {
                ShellDelegate delegate = mShellPermissionDelegates.get(uid);
                return delegate != null && TextUtils.equals(delegate.mPackageName, packageName);
            }
        }

        @Override
        public boolean hasOverriddenPermissions() {
            synchronized (mLock) {
                return mOverridePermissionStates != null;
            }
        }

        @Override
        public boolean isDelegateAndOwnerUid(int uid) {
            synchronized (mLock) {
                return mShellPermissionDelegates.indexOfKey(uid) >= 0
                        || mOwnerUids.indexOfValue(uid) >= 0;
            }
        }

        @Override
        public boolean hasDelegateOrOverrides() {
            synchronized (mLock) {
                return hasShellPermissionDelegate() || hasOverriddenPermissions();
            }
        }

        @Override
        public int checkPermission(@NonNull String packageName, @NonNull String permissionName,
                @NonNull String persistentDeviceId, @UserIdInt int userId,
                @NonNull QuadFunction<String, String, String, Integer, Integer> superImpl) {
            boolean useShellDelegate;
            boolean hasOverridePermissionStates;

            synchronized (mLock) {
                useShellDelegate = false;
                if (!SHELL_PKG.equals(packageName)) {
                    for (int i = 0; i < mShellPermissionDelegates.size(); i++) {
                        int delegateUid = mShellPermissionDelegates.keyAt(i);
                        if (Flags.enableConcurrentUiAutomation()
                                && UserHandle.getUserId(delegateUid) != userId) {
                            continue;
                        }
                        ShellDelegate delegate = mShellPermissionDelegates.valueAt(i);
                        if (TextUtils.equals(delegate.mPackageName, packageName)
                                && isDelegatePermission(delegate, permissionName)) {
                            useShellDelegate = true;
                            break;
                        }
                    }
                }
                hasOverridePermissionStates = mOverridePermissionStates != null;
            }

            if (!useShellDelegate && hasOverridePermissionStates) {
                int uid = LocalServices.getService(PackageManagerInternal.class)
                        .getPackageUid(packageName, 0, userId);
                if (uid >= 0) {
                    synchronized (mLock) {
                        if (mOverridePermissionStates != null) {
                            Map<String, Integer> permissionGrants =
                                    mOverridePermissionStates.get(uid);
                            if (permissionGrants != null
                                    && permissionGrants.containsKey(permissionName)) {
                                return permissionGrants.get(permissionName);
                            }
                        }
                    }
                }
            }

            if (useShellDelegate) {
                final long identity = Binder.clearCallingIdentity();
                try {
                    return checkPermission(SHELL_PKG, permissionName, persistentDeviceId, userId,
                            superImpl);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            return superImpl.apply(packageName, permissionName, persistentDeviceId, userId);
        }

        @Override
        public int checkUidPermission(int uid, @NonNull String permissionName,
                @NonNull String persistentDeviceId,
                @NonNull TriFunction<Integer, String, String, Integer> superImpl) {
            boolean useShellDelegate = shouldUseShellDelegateForPermission(uid, permissionName);
            synchronized (mLock) {
                if (!useShellDelegate && mOverridePermissionStates != null) {
                    Map<String, Integer> permissionGrants = mOverridePermissionStates.get(uid);
                    if (permissionGrants != null && permissionGrants.containsKey(permissionName)) {
                        return permissionGrants.get(permissionName);
                    }
                }
            }

            if (useShellDelegate) {
                final long identity = Binder.clearCallingIdentity();
                try {
                    return checkUidPermission(Process.SHELL_UID, permissionName, persistentDeviceId,
                            superImpl);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            return superImpl.apply(uid, permissionName, persistentDeviceId);
        }

        @Override
        public int checkOperation(int code, int uid, @Nullable String packageName,
                @Nullable String attributionTag, int virtualDeviceId, boolean raw,
                @NonNull HexFunction<Integer, Integer, String, String, Integer, Boolean, Integer>
                        superImpl) {
            boolean useShellDelegate = shouldUseShellDelegate(uid, code);

            if (useShellDelegate) {
                final int shellUid = UserHandle.getUid(UserHandle.getUserId(uid),
                        Process.SHELL_UID);
                final long identity = Binder.clearCallingIdentity();
                try {
                    return superImpl.apply(code, shellUid, SHELL_PKG, null, virtualDeviceId, raw);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            return superImpl.apply(code, uid, packageName, attributionTag, virtualDeviceId, raw);
        }

        @Override
        public int checkAudioOperation(int code, int usage, int uid, @Nullable String packageName,
                @NonNull QuadFunction<Integer, Integer, Integer, String, Integer> superImpl) {
            boolean useShellDelegate = shouldUseShellDelegate(uid, code);

            if (useShellDelegate) {
                final int shellUid = UserHandle.getUid(UserHandle.getUserId(uid),
                        Process.SHELL_UID);
                final long identity = Binder.clearCallingIdentity();
                try {
                    return superImpl.apply(code, usage, shellUid, SHELL_PKG);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            return superImpl.apply(code, usage, uid, packageName);
        }

        @Override
        public SyncNotedAppOp noteOperation(int code, int uid, @Nullable String packageName,
                @Nullable String featureId, int virtualDeviceId, boolean shouldCollectAsyncNotedOp,
                @Nullable String message, boolean shouldCollectMessage, int notedCount,
                @NonNull NonaFunction<Integer, Integer, String, String, Integer, Boolean, String,
                                        Boolean, Integer, SyncNotedAppOp> superImpl) {
            boolean useShellDelegate = shouldUseShellDelegate(uid, code);

            if (useShellDelegate) {
                final int shellUid = UserHandle.getUid(UserHandle.getUserId(uid),
                        Process.SHELL_UID);
                final long identity = Binder.clearCallingIdentity();
                try {
                    return superImpl.apply(code, shellUid, SHELL_PKG, featureId, virtualDeviceId,
                            shouldCollectAsyncNotedOp, message, shouldCollectMessage, notedCount);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            return superImpl.apply(code, uid, packageName, featureId, virtualDeviceId,
                    shouldCollectAsyncNotedOp, message, shouldCollectMessage, notedCount);
        }

        @Override
        public SyncNotedAppOp noteProxyOperation(int code,
                @NonNull AttributionSource attributionSource, boolean shouldCollectAsyncNotedOp,
                @Nullable String message, boolean shouldCollectMessage, boolean skiProxyOperation,
                @NonNull HexFunction<Integer, AttributionSource, Boolean, String, Boolean,
                        Boolean, SyncNotedAppOp> superImpl) {
            boolean isDelegateOp = false;
            boolean nextIsDelegate = false;
            int nextUid = -1;
            int uid = attributionSource.getUid();

            synchronized (mLock) {
                ShellDelegate delegate = mShellPermissionDelegates.get(uid);
                isDelegateOp = delegate != null && isDelegateOp(delegate, code);

                AttributionSource next = attributionSource.getNext();
                if (next != null) {
                    nextUid = next.getUid();
                    ShellDelegate nextDelegate = mShellPermissionDelegates.get(nextUid);
                    nextIsDelegate = nextDelegate != null && isDelegateOp(nextDelegate, code);
                }
            }

            if (!isDelegateOp && !nextIsDelegate) {
                return superImpl.apply(code, attributionSource, shouldCollectAsyncNotedOp, message,
                        shouldCollectMessage, skiProxyOperation);
            }

            final int shellUid = UserHandle.getUid(
                    UserHandle.getUserId(uid), Process.SHELL_UID);
            AttributionSource next = attributionSource.getNext();

            if (nextIsDelegate && next != null) {
                int nextShellUid = UserHandle.getUid(
                        UserHandle.getUserId(nextUid), Process.SHELL_UID);
                next = new AttributionSource(nextShellUid, Process.INVALID_PID,
                        SHELL_PKG, next.getAttributionTag(), next.getToken(),
                        /*renouncedPermissions*/ null,
                        next.getDeviceId(), next.getNext());
                attributionSource = new AttributionSource(attributionSource, next);
            }

            if (isDelegateOp) {
                attributionSource = new AttributionSource(shellUid, Process.INVALID_PID, SHELL_PKG,
                        attributionSource.getAttributionTag(),
                        attributionSource.getToken(), /*renouncedPermissions*/ null,
                        attributionSource.getDeviceId(), attributionSource.getNext());
            }

            final long identity = Binder.clearCallingIdentity();
            try {
                return superImpl.apply(code, attributionSource, shouldCollectAsyncNotedOp, message,
                        shouldCollectMessage, skiProxyOperation);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        public SyncNotedAppOp startOperation(@NonNull IBinder token, int code, int uid,
                @Nullable String packageName, @Nullable String attributionTag, int virtualDeviceId,
                boolean startIfModeDefault, boolean shouldCollectAsyncNotedOp,
                @Nullable String message, boolean shouldCollectMessage,
                @AttributionFlags int attributionFlags, int attributionChainId,
                @NonNull DodecFunction<IBinder, Integer, Integer, String, String, Integer, Boolean,
                        Boolean, String, Boolean, Integer, Integer, SyncNotedAppOp> superImpl) {
            boolean useShellDelegate = shouldUseShellDelegate(uid, code);

            if (useShellDelegate) {
                final int shellUid = UserHandle.getUid(UserHandle.getUserId(uid),
                        Process.SHELL_UID);
                final long identity = Binder.clearCallingIdentity();
                try {
                    return superImpl.apply(token, code, shellUid, SHELL_PKG, attributionTag,
                            virtualDeviceId, startIfModeDefault, shouldCollectAsyncNotedOp, message,
                            shouldCollectMessage, attributionFlags, attributionChainId);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            return superImpl.apply(token, code, uid, packageName, attributionTag, virtualDeviceId,
                    startIfModeDefault, shouldCollectAsyncNotedOp, message, shouldCollectMessage,
                    attributionFlags, attributionChainId);
        }

        @Override
        public SyncNotedAppOp startProxyOperation(@NonNull IBinder clientId, int code,
                @NonNull AttributionSource attributionSource, boolean startIfModeDefault,
                boolean shouldCollectAsyncNotedOp, @Nullable String message,
                boolean shouldCollectMessage, boolean skipProxyOperation,
                @AttributionFlags int proxyAttributionFlags,
                @AttributionFlags int proxiedAttributionFlags, int attributionChainId,
                @NonNull UndecFunction<IBinder, Integer, AttributionSource, Boolean,
                        Boolean, String, Boolean, Boolean, Integer, Integer, Integer,
                        SyncNotedAppOp> superImpl) {
            boolean useShellDelegate = shouldUseShellDelegate(attributionSource.getUid(), code);

            if (useShellDelegate) {
                final int shellUid = UserHandle.getUid(UserHandle.getUserId(
                        attributionSource.getUid()), Process.SHELL_UID);
                final long identity = Binder.clearCallingIdentity();
                try {
                    return superImpl.apply(clientId, code,
                            new AttributionSource(shellUid, Process.INVALID_PID, SHELL_PKG,
                                    attributionSource.getAttributionTag(),
                                    attributionSource.getToken(), /*renouncedPermissions*/ null,
                                    attributionSource.getDeviceId(), attributionSource.getNext()),
                            startIfModeDefault, shouldCollectAsyncNotedOp, message,
                            shouldCollectMessage, skipProxyOperation, proxyAttributionFlags,
                            proxiedAttributionFlags, attributionChainId);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            return superImpl.apply(clientId, code, attributionSource, startIfModeDefault,
                    shouldCollectAsyncNotedOp, message, shouldCollectMessage, skipProxyOperation,
                    proxyAttributionFlags, proxiedAttributionFlags, attributionChainId);
        }

        @Override
        public void finishProxyOperation(@NonNull IBinder clientId, int code,
                @NonNull AttributionSource attributionSource, boolean skipProxyOperation,
                @NonNull QuadFunction<IBinder, Integer, AttributionSource, Boolean,
                        Void> superImpl) {
            boolean useShellDelegate = shouldUseShellDelegate(attributionSource.getUid(), code);

            if (useShellDelegate) {
                final int shellUid = UserHandle.getUid(UserHandle.getUserId(
                        attributionSource.getUid()), Process.SHELL_UID);
                final long identity = Binder.clearCallingIdentity();
                try {
                    superImpl.apply(clientId, code,
                            new AttributionSource(shellUid, Process.INVALID_PID, SHELL_PKG,
                                    attributionSource.getAttributionTag(),
                                    attributionSource.getToken(), /*renouncedPermissions*/ null,
                                    attributionSource.getDeviceId(), attributionSource.getNext()),
                            skipProxyOperation);
                    return;
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            superImpl.apply(clientId, code, attributionSource, skipProxyOperation);
        }

        @Override
        public void finishOperation(IBinder clientId, int code, int uid, String packageName,
                String attributionTag, int virtualDeviceId, @NonNull HexConsumer<IBinder, Integer,
                                        Integer, String, String, Integer> superImpl) {
            boolean useShellDelegate = shouldUseShellDelegate(uid, code);

            if (useShellDelegate) {
                final int shellUid =
                        UserHandle.getUid(UserHandle.getUserId(uid), Process.SHELL_UID);
                final long identity = Binder.clearCallingIdentity();
                try {
                    superImpl.accept(clientId, code, shellUid, SHELL_PKG, attributionTag,
                            virtualDeviceId);
                    return;
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            superImpl.accept(clientId, code, uid, packageName, attributionTag,
                    virtualDeviceId);
        }

        private boolean shouldUseShellDelegate(int uid, int code) {
            synchronized (mLock) {
                ShellDelegate delegate = mShellPermissionDelegates.get(uid);
                return delegate != null && isDelegateOp(delegate, code);
            }
        }

        private boolean shouldUseShellDelegateForPermission(int uid, String permissionName) {
            synchronized (mLock) {
                ShellDelegate delegate = mShellPermissionDelegates.get(uid);
                return UserHandle.getAppId(uid) != Process.SHELL_UID
                        && delegate != null
                        && isDelegatePermission(delegate, permissionName);
            }
        }

        private boolean isDelegatePermission(@NonNull ShellDelegate delegate,
                @NonNull String permission) {
            // null permissions means all permissions are delegated
            return delegate.mAllPermissions
                    || ArrayUtils.contains(delegate.mPermissions, permission);
        }

        private boolean isDelegateOp(@NonNull ShellDelegate delegate, int code) {
            if (delegate.mAllPermissions) {
                return true;
            }
            // no permission for the op means the op is targeted
            final String permission = AppOpsManager.opToPermission(code);
            if (permission == null) {
                return true;
            }
            return isDelegatePermission(delegate, permission);
        }


    }
}
