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

package com.android.server.privatecompute;

import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_DATA_MIGRATION_STATE_CHANGED__MIGRATION_STATE__NON_PCC_DATA_MIGRATION_SERVICE_STARTED;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_WRITE_TO_AUDIT_LOG__WRITE_TYPE__BATCHED;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_WRITE_TO_AUDIT_LOG__WRITE_TYPE__DIRECT;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_WRITE_TO_AUDIT_LOG__WRITE_TYPE__NATIVE;

import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.annotation.RequiresPermission;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.app.ondeviceintelligence.contentprotection.ContentProtectionResponse;
import android.app.privatecompute.AssistantQueryRequest;
import android.app.privatecompute.AuditLogDataEntry;
import android.app.privatecompute.AuditLogDataQuery;
import android.app.privatecompute.AuditLogMetadata;
import android.app.privatecompute.DataMigrationToPccService;
import android.app.privatecompute.EgressRequest;
import android.app.privatecompute.IAuditLogDataCallback;
import android.app.privatecompute.IAuditLogMetadataCallback;
import android.app.privatecompute.IAuditModeStatusListener;
import android.app.privatecompute.IDataMigrationToPccService;
import android.app.privatecompute.IEgressCallback;
import android.app.privatecompute.IMigrationRequestResultReceiver;
import android.app.privatecompute.IMigrationRequestResultSender;
import android.app.privatecompute.IPccSandboxManager;
import android.app.privatecompute.IPccSandboxManagerNative;
import android.app.privatecompute.IResultCallback;
import android.app.privatecompute.MigrationException;
import android.app.privatecompute.MigrationRequestResult;
import android.app.privatecompute.PccEgressException;
import android.app.privatecompute.PccSandboxManager;
import android.app.privatecompute.flags.Flags;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ParceledListSlice;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.ParcelableException;
import android.os.PermissionEnforcer;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.ShellCommand;
import android.os.SystemClock;
import android.os.Trace;
import android.os.UserHandle;
import android.service.personalcontext.UnderstanderSettings;
import android.service.personalcontext.hint.BundleHint;
import android.sysprop.PccProperties;
import android.util.IntArray;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
  * Implementation of the {@link IPccSandboxManager} binder service.
  */
public class PccSandboxManagerServiceImpl extends IPccSandboxManager.Stub {

    private static final String TAG = "PccSandboxManagerServiceImpl";

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    static final long AUDIT_LOG_CLEANUP_INTERVAL_MS = 12 * 60 * 60 * 1000L; // 12 hours

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    static final long POST_FULL_AUDIT_CLEANUP_DELAY_MS = 12 * 60 * 60 * 1000L; // 12 hours

    static final String GATEWAY_EGRESS = "egress_gateway";
    static final String GATEWAY_NONE = "gateway_none";

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    static final String DEFAULT_ASSISTANT = "default_assistant";

    private static final Set<Integer> LIMITED_DATA_ENTRY_TYPES = Set.of(
            AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE,
            AuditLogDataEntry.ENTRY_TYPE_PCC_GATEWAY_NETWORK
    );

    private final Context mContext;
    private final PackageManagerInternal mPackageManagerInternal;
    private final EgressReminderHandler mEgressReminderHandler;
    private final EgressValidationHelper mEgressValidationHelper;
    private final Injector mInjector;

    private static final int SESSION_ID_CACHE_INITIAL_CAPACITY = 16;
    private static final float SESSION_ID_CACHE_LOAD_FACTOR = 0.75f;
    // We should never hit 1000; the limit is just there to prevent OOM error in the platform.
    private static final int SESSION_ID_CACHE_MAX_CAPACITY = 1000;
    // 10 KB limit.
    private static final int MAX_EGRESS_QUERY_SIZE_BYTES = 10 * 1024;

    // Guards mConsumedSessionIdsPerUser and ensures atomic check-and-act for session ID
    // consumption.
    private final Object mLock = new Object();
    private final SparseArray<Set<String>> mConsumedSessionIdsPerUser = new SparseArray<>();

    // Only instantiated when audit mode is enabled.
    @GuardedBy("mAuditModeLock")
    @VisibleForTesting
    final SparseArray<AuditModeContext> mAuditModeContexts = new SparseArray<>();

    @VisibleForTesting final Object mAuditModeLock = new Object();
    private final ExecutorService mExecutorService;
    private final ExecutorService mIoExecutorService;

    private PccSandboxManagerInternal mInternal;
    private final PccSandboxManagerNativeImpl mNativeImpl = new PccSandboxManagerNativeImpl();

    private final AssistantQueryEgressRateLimiter mRateLimiter;
    private final RemoteCallbackList<IAuditModeStatusListener> mAuditModeStatusListeners =
            new RemoteCallbackList<>();
    private final ContentProtectionHandler mContentProtectionHandler;
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    final AlarmManager.OnAlarmListener mAuditLogCleanupListener;

    private final BroadcastReceiver mUserUnlockedReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (Intent.ACTION_USER_UNLOCKED.equals(intent.getAction())) {
                        int userId =
                                intent.getIntExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_NULL);
                        if (userId != UserHandle.USER_NULL) {
                            onUserUnlocked(userId);
                        }
                    }
                }
            };

    private final BroadcastReceiver mUserRemovedReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (Intent.ACTION_USER_REMOVED.equals(intent.getAction())) {
                        int userId =
                                intent.getIntExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_NULL);
                        if (userId != UserHandle.USER_NULL) {
                            onUserStopped(userId);
                        }
                    }
                }
            };

    private final AuditLogDatabaseManager mDatabaseManager;

    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
    public PccSandboxManagerServiceImpl(
            Context context,
            EgressValidationHelper egressValidationHelper,
            EgressReminderHandler egressReminderHandler) {
        this(
                context,
                egressValidationHelper,
                egressReminderHandler,
                new Injector());
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
    public PccSandboxManagerServiceImpl(
            Context context,
            EgressValidationHelper egressValidationHelper,
            EgressReminderHandler egressReminderHandler,
            Injector injector) {
        super(injector.getPermissionEnforcer(context));
        mContext = context;
        mPackageManagerInternal = LocalServices.getService(PackageManagerInternal.class);
        mEgressValidationHelper = egressValidationHelper;
        mEgressReminderHandler = egressReminderHandler;
        mInjector = injector;
        mExecutorService = mInjector.getExecutorService();
        mIoExecutorService = mInjector.getIoExecutorService();
        mDatabaseManager = mInjector.getDatabaseManager(mContext);
        mRateLimiter = new AssistantQueryEgressRateLimiter();
        mContentProtectionHandler =
                new ContentProtectionHandler(mContext, mExecutorService, this);
        mAuditLogCleanupListener = () -> mExecutorService.execute(this::runAuditLogCleanupTask);

        if (!Flags.enablePccAuditabilityUpdates()) {
            mContext.registerReceiverForAllUsers(
                    mUserUnlockedReceiver,
                    new IntentFilter(Intent.ACTION_USER_UNLOCKED),
                    /* broadcastPermission= */ null,
                    mInjector.getHandler(mInjector.getBackgroundLooper()));
        }
        if (Flags.enablePccAuditabilityUpdates()) {
            mContext.registerReceiverForAllUsers(
                    mUserRemovedReceiver,
                    new IntentFilter(Intent.ACTION_USER_REMOVED),
                    /* broadcastPermission= */ null,
                    mInjector.getHandler(mInjector.getBackgroundLooper()));
        }
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    AuditLogDatabaseManager getDatabaseManager() {
        return mDatabaseManager;
    }

    /**
     * Executes the background audit log cleanup task.
     *
     * <p>When {@link Flags#enablePccAuditabilityUpdates()} is enabled, this runs 12 hours after an
     * All/Full audit session ends and purges expired rows from the SQLite database for all unlocked
     * users without rescheduling.
     *
     * <p>When {@link Flags#enablePccAuditabilityUpdates()} is disabled, this runs periodically
     * every 12 hours (and when audit mode is toggled off) to clear legacy flat files for all
     * unlocked users, continuously rescheduling itself.
     */
    private void runAuditLogCleanupTask() {
        final long token = Binder.clearCallingIdentity();
        try {
            if (Flags.enablePccAuditabilityUpdates()) {
                for (int userId : mInjector.getUnlockedUserIds()) {
                    deleteNonLimitedDataAndVacuum(userId);
                }
            } else {
                clearAuditLogsForAllUsers();
                if (mInjector.auditModeEnabled() || !Flags.enablePccAuditLogPccToPcsLogging()) {
                    rescheduleAuditLogCleanup();
                }
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private void rescheduleAuditLogCleanup() {
        AlarmManager am = mInjector.getAlarmManager(mContext);
        if (am == null) {
            return;
        }
        // Cancel any existing alarm to avoid duplicate alarms.
        am.cancel(mAuditLogCleanupListener);
        long triggerAtMillis = mInjector.getElapsedRealtime() + AUDIT_LOG_CLEANUP_INTERVAL_MS;
        am.set(
                AlarmManager.ELAPSED_REALTIME,
                triggerAtMillis,
                TAG,
                mAuditLogCleanupListener,
                mInjector.getHandler(mInjector.getBackgroundLooper()));
    }

    private void cancelAuditLogCleanup() {
        AlarmManager am = mInjector.getAlarmManager(mContext);
        if (am == null) {
            return;
        }
        am.cancel(mAuditLogCleanupListener);
    }

    private void schedulePostFullAuditCleanup() {
        AlarmManager am = mInjector.getAlarmManager(mContext);
        if (am == null) {
            return;
        }
        am.cancel(mAuditLogCleanupListener);
        long triggerAtMillis =
                mInjector.getElapsedRealtime() + POST_FULL_AUDIT_CLEANUP_DELAY_MS;
        am.set(
                AlarmManager.ELAPSED_REALTIME,
                triggerAtMillis,
                TAG,
                mAuditLogCleanupListener,
                mInjector.getHandler(mInjector.getBackgroundLooper()));
    }

    private void clearAuditFlatFilesForUser(int userId) {
        mInjector.deleteAuditLogFilesFlatFiles(userId);
    }


    private void clearAuditLogsForAllUsers() {
        for (int userId : mInjector.getUnlockedUserIds()) {
            clearAuditFlatFilesForUser(userId);
        }
    }

    void onUserStopped(@UserIdInt int userId) {
        mExecutorService.execute(
                () -> {
                    synchronized (mAuditModeLock) {
                        AuditModeContext context = mAuditModeContexts.get(userId);
                        if (context != null) {
                            context.stopAuditing();
                            mAuditModeContexts.remove(userId);
                        }
                    }
                    mDatabaseManager.removeUser(userId);
                });
    }

    private void clearAndVacuumForAllUsers() {
        for (int userId : mInjector.getUnlockedUserIds()) {
            synchronized (mAuditModeLock) {
                AuditModeContext context = mAuditModeContexts.get(userId);
                if (context != null) {
                    context.clearDatabaseAndVacuum();
                    continue;
                }
            }
            mDatabaseManager.clearAndVacuumAsync(userId);
        }
    }

    private void deleteNonLimitedDataAndVacuum(@UserIdInt int userId) {
        if (!Flags.enablePccAuditabilityUpdates()) {
            return;
        }
        try {
            mDatabaseManager.deleteNonLimitedDataAndVacuumAsync(userId);
        } catch (Exception e) {
            Log.e(TAG, "Failed to delete non-limited audit data and vacuum for user " + userId, e);
        }
    }
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    void stopAudit() {
        synchronized (mAuditModeLock) {
            for (int i = 0; i < mAuditModeContexts.size(); i++) {
                mAuditModeContexts.valueAt(i).stopAuditing();
            }
            mAuditModeContexts.clear();
        }
    }

    @VisibleForTesting
    static class Injector {
        int getCallingUid() {
            return Binder.getCallingUid();
        }

        String getNameForUid(Context context, int uid) {
            return context.getPackageManager().getNameForUid(uid);
        }

        Handler getHandler(Looper looper) {
            return new Handler(looper);
        }

        int getAuditModeStatus() {
            return PccProperties.audit_mode_status()
                    .map(s -> switch (s) {
                        case OFF -> PccSandboxManager.STATUS_OFF;
                        case LIMITED -> PccSandboxManager.STATUS_LIMITED;
                        case ALL -> PccSandboxManager.STATUS_ALL;
                        default -> PccSandboxManager.STATUS_LIMITED;
                    })
                    .orElse(PccSandboxManager.STATUS_LIMITED);
        }

        boolean auditModeEnabled() {
            return PccProperties.audit_mode_enabled().orElse(false);
        }

        void setAuditModeStatus(int status) {
            PccProperties.audit_mode_status_values syspropStatus;
            switch (status) {
                case PccSandboxManager.STATUS_OFF ->
                        syspropStatus = PccProperties.audit_mode_status_values.OFF;
                case PccSandboxManager.STATUS_LIMITED ->
                        syspropStatus = PccProperties.audit_mode_status_values.LIMITED;
                case PccSandboxManager.STATUS_ALL ->
                        syspropStatus = PccProperties.audit_mode_status_values.ALL;
                default ->
                        syspropStatus = PccProperties.audit_mode_status_values.LIMITED;
            }
            try {
                PccProperties.audit_mode_status(syspropStatus);
            } catch (RuntimeException e) {
                Log.w(TAG, "Failed to set audit_mode_status sysprop", e);
            }
            if (!Flags.enablePccAuditabilityUpdates()) {
                PccProperties.audit_mode_enabled(status != PccSandboxManager.STATUS_OFF);
            }
        }

        AlarmManager getAlarmManager(Context context) {
            return context.getSystemService(AlarmManager.class);
        }

        Looper getBackgroundLooper() {
            return BackgroundThread.get().getLooper();
        }

        public boolean isPrivateComputeServicesUid(int uid) {
            return false;
        }

        long auditModeDatabaseMaxSize() {
            int maxSizeKb =
                    PccProperties.audit_mode_log_file_max_size_kb()
                            .orElse(AuditModeContext.DEFAULT_MAX_SIZE_KB);
            if (maxSizeKb <= 0) {
                maxSizeKb = AuditModeContext.DEFAULT_MAX_SIZE_KB;
            }
            return (long) maxSizeKb * 1024L; // Convert KB to Bytes
        }

        PermissionEnforcer getPermissionEnforcer(Context context) {
            return PermissionEnforcer.fromContext(context);
        }

        long getElapsedRealtime() {
            return SystemClock.elapsedRealtime();
        }

        ExecutorService getExecutorService() {
            return Executors.newSingleThreadExecutor();
        }

        ExecutorService getIoExecutorService() {
            return Executors.newSingleThreadExecutor();
        }

        File getAuditLogFilesDirectory(int userId) {
            return new File(Environment.getDataMiscCeDirectory(userId),
                    AuditModeContext.AUDIT_LOG_FILES_DIRNAME);
        }

        void deleteAuditLogFilesFlatFiles(int userId) {
            AuditModeContext.deleteAuditLogFilesFlatFiles(getAuditLogFilesDirectory(userId));
        }

        int[] getUnlockedUserIds() {
            IntArray userIds = new IntArray();
            UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
            if (umi != null) {
                for (int userId : umi.getUserIds()) {
                    if (umi.isUserUnlockingOrUnlocked(userId)) {
                        userIds.add(userId);
                    }
                }
            }
            return userIds.toArray();
        }

        AuditLogDatabaseManager getDatabaseManager(Context context) {
            return new AuditLogDatabaseManager(context);
        }

        @RequiresPermission(anyOf = {
                android.Manifest.permission.INTERACT_ACROSS_USERS_FULL,
                android.Manifest.permission.INTERACT_ACROSS_USERS
        })
        int getCurrentUser() {
            return ActivityManager.getCurrentUser();
        }
    }

    @RequiresPermission(anyOf = {
            android.Manifest.permission.INTERACT_ACROSS_USERS_FULL,
            android.Manifest.permission.INTERACT_ACROSS_USERS
    })
    int getCurrentUser() {
        return mInjector.getCurrentUser();
    }

    public void setPccSandboxManagerInternal(PccSandboxManagerInternal internal) {
        mInternal = internal;
    }

    public ExecutorService getExecutorService() {
        return mExecutorService;
    }

    public IBinder getNativeBinder() {
        return mNativeImpl;
    }

    @Override
    @RequiresNoPermission
    public boolean isPrivateComputeServicesUid(int uid) {
        if (mInjector.isPrivateComputeServicesUid(uid)) {
            return true;
        }
        // Private Compute Services packages must be assigned from Application
        // UID range.
        if (!Process.isApplicationUid(uid)) {
            return false;
        }

        PackageManager pm = mContext.getPackageManager();
        final String[] packagesForUid = pm.getPackagesForUid(uid);
        if (packagesForUid == null || packagesForUid.length == 0) {
            return false;
        }

        for (String packageName : packagesForUid) {
            if (pm.checkPermission(
                            android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES,
                            packageName)
                    == PackageManager.PERMISSION_GRANTED) {
                return true;
            }
        }

        return false;
    }

    @Override
    @RequiresNoPermission
    public boolean isPccTrustedSystemComponent(int uid, String packageName) {
        if (mInternal == null) {
            return false;
        }
        return mInternal.isPccTrustedSystemComponent(uid, packageName);
    }

    private boolean isPccAllowedPackage(String packageName, int userId) {
        if (mInternal == null) {
            return false;
        }
        return mInternal.isPccAllowedPackage(packageName, userId);
    }

    private boolean isAuditModeEnabled() {
        return Flags.enablePccAuditabilityUpdates()
                ? mInjector.getAuditModeStatus() != PccSandboxManager.STATUS_OFF
                : mInjector.auditModeEnabled();
    }

    @Override
    @RequiresNoPermission
    public void writeToAuditLog(@NonNull PersistableBundle bundle, @NonNull String packageName) {
        try {
            PrivateComputeStatsLogUtil.logPccWriteToAuditLog(
                    PCC_WRITE_TO_AUDIT_LOG__WRITE_TYPE__DIRECT);
            writeToAuditLogInternal(bundle, packageName);
        } catch (SecurityException e) {
            Log.e(TAG, "Failed to write to audit log: " + e);
            // No feedback is given to the app.
        }
    }

    @Override
    @RequiresNoPermission
    public void batchWriteToAuditLog(
            @NonNull List<PersistableBundle> bundles, @NonNull String packageName) {
        try {
            PrivateComputeStatsLogUtil.logPccWriteToAuditLog(
                    PCC_WRITE_TO_AUDIT_LOG__WRITE_TYPE__BATCHED);
            writeToAuditLogInternal(bundles, packageName);
        } catch (SecurityException e) {
            Log.e(TAG, "Failed to batch write to audit log: " + e);
            // No feedback is given to the app.
        }
    }

    /**
     * Internal method with feedback to the caller, for testing. Returns true if the writes was
     * successfully scheduled.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    boolean writeToAuditLogInternal(@NonNull PersistableBundle bundle, @NonNull String packageName)
            throws SecurityException {
        final int callingUid = mInjector.getCallingUid();
        return writeToAuditLogInternal(
                bundle, packageName, UserHandle.getUserId(callingUid), callingUid);
    }

    /**
     * Internal method with feedback to the caller, for testing. Returns true if the writes was
     * successfully scheduled.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    boolean writeToAuditLogInternal(
            @NonNull List<PersistableBundle> data, @NonNull String packageName)
            throws SecurityException {
        final int callingUid = mInjector.getCallingUid();
        return writeToAuditLogInternal(
                data, packageName, UserHandle.getUserId(callingUid), callingUid);
    }

    boolean writeToAuditLogInternal(
            @NonNull PersistableBundle bundle,
            @NonNull String packageName,
            int userId,
            int callingUid)
            throws SecurityException {
        return writeToAuditLogInternal(List.of(bundle), packageName, userId, callingUid);
    }

    boolean writeToAuditLogInternal(
            @NonNull List<PersistableBundle> data,
            @NonNull String packageName,
            int userId,
            int callingUid)
            throws SecurityException {
        // If the call originates from system_server (via PccSandboxManagerInternal), we
        // bypass the isSameApp validation as system_server is trusted to act on behalf of users.
        if (callingUid != Process.SYSTEM_UID) {
            if (!mPackageManagerInternal.isSameApp(packageName, callingUid, userId)) {
                // We don't report the security exception to apps, but we log it.
                throw new SecurityException(
                        "Package name "
                                + packageName
                                + " does not match calling UID "
                                + callingUid);
            }
        }

        int logUid = callingUid;
        // For system_server calls, we resolve the target app's UID for the target userId.
        // The audit log entries must be associated with the app's UID, not SYSTEM_UID.
        if (callingUid == Process.SYSTEM_UID) {
            logUid = mPackageManagerInternal.getPackageUid(packageName, 0, userId);
            if (logUid == Process.INVALID_UID) {
                Log.w(TAG, "Package " + packageName + " not found for user " + userId);
                return false;
            }
            if (!isPccTrustedSystemComponent(logUid, packageName)
                    && !isPccAllowedPackage(packageName, userId)) {
                logUid = mPackageManagerInternal.getPccUidForPackage(packageName, 0, userId);
            }
        }

        if (!Process.isPrivateComputeCoreUid(logUid)
                && !isPccTrustedSystemComponent(logUid, packageName)
                && !isPccAllowedPackage(packageName, userId)) {
            return false;
        }

        synchronized (mAuditModeLock) {
            boolean auditEnabled = isAuditModeEnabled();
            if (!auditEnabled) {
                if (!Flags.enablePccAuditabilityUpdates()) {
                    // If audit mode was toggled off, clean up, including writing pending data to
                    // disk.
                    if (mAuditModeContexts.size() > 0) {
                        stopAudit();
                        if (Flags.enablePccAuditLogPccToPcsLogging()) {
                            rescheduleAuditLogCleanup();
                        } else {
                            runAuditLogCleanupTask();
                        }
                    }
                }
                return false;
            }
            int auditStatus = Flags.enablePccAuditabilityUpdates()
                    ? mInjector.getAuditModeStatus()
                    : PccSandboxManager.STATUS_OFF;

            boolean isSystemServer = callingUid == Process.SYSTEM_UID;
            boolean isPcs = isPrivateComputeServicesUid(callingUid);
            String gatewayPackageName;
            if (isSystemServer) {
                gatewayPackageName = GATEWAY_EGRESS;
            } else if (isPcs) {
                gatewayPackageName = mInjector.getNameForUid(mContext, callingUid);
            } else if (Process.isPrivateComputeCoreUid(callingUid)) {
                gatewayPackageName = GATEWAY_NONE;
            } else {
                gatewayPackageName = null;
            }
            AuditModeContext context = mAuditModeContexts.get(userId);
            if (context == null) {
                if (!Flags.enablePccAuditabilityUpdates()) {
                    // When we start auditing for the first user, clean up any old audit log files.
                    if (mAuditModeContexts.size() == 0) {
                        runAuditLogCleanupTask();
                    }
                }
                context =
                        AuditModeContext.create(
                                mContext,
                                userId,
                                mInjector.getAuditLogFilesDirectory(userId),
                                null,
                                null,
                                mDatabaseManager);
                mAuditModeContexts.put(userId, context);
            }
            for (PersistableBundle bundle : data) {
                if (bundle == null) {
                    continue;
                }
                int entryType =
                        bundle.getInt(
                                AuditLogBundleKeys.ENTRY_TYPE,
                                AuditLogDataEntry.ENTRY_TYPE_UNKNOWN);

                if (entryType == AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE
                        && !isSystemServer) {
                    throw new SecurityException(
                            "Only system server (SYSTEM_UID) can log "
                                    + "ENTRY_TYPE_PROACTIVE_ASSISTANCE entries");
                }
                int feature =
                        bundle.getInt(
                                AuditLogBundleKeys.FEATURE,
                                AuditLogDataEntry.FEATURE_UNSET);
                if (isSystemServer) {
                    entryType = AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE;
                    feature = AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE;
                }
                if (isPcs && bundle.containsKey(AuditLogBundleKeys.URL)) {
                    entryType = AuditLogDataEntry.ENTRY_TYPE_PCC_GATEWAY_NETWORK;
                }

                boolean isLimitedData = LIMITED_DATA_ENTRY_TYPES.contains(entryType);

                if (Flags.enablePccAuditabilityUpdates()
                        && auditStatus == PccSandboxManager.STATUS_LIMITED
                        && !isLimitedData) {
                    continue;
                }

                PersistableBundle clientBundle = new PersistableBundle(bundle);
                PersistableBundle envelope = new PersistableBundle();
                envelope.putInt(AuditLogBundleKeys.ENTRY_TYPE, entryType);
                envelope.putInt(AuditLogBundleKeys.FEATURE, feature);
                envelope.putBoolean(SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA, isLimitedData);

                moveStringValue(clientBundle, envelope, AuditLogBundleKeys.TRIGGER);
                moveStringValue(clientBundle, envelope, AuditLogBundleKeys.EGRESS_PACKAGE_NAME);
                moveIntValue(clientBundle, envelope, AuditLogBundleKeys.DESTINATION_UID);
                moveStringValue(clientBundle, envelope, AuditLogBundleKeys.QUERY);
                moveStringValue(clientBundle, envelope, AuditLogBundleKeys.RESPONSE);

                clientBundle.remove(AuditLogBundleKeys.ENTRY_TYPE);
                clientBundle.remove(AuditLogBundleKeys.FEATURE);

                envelope.putPersistableBundle(SqliteAuditLogDatabase.KEY_DATA_BUNDLE, clientBundle);
                context.writeToAuditLog(envelope, packageName, logUid, gatewayPackageName);
            }
        }
        return true;
    }

    /**
     * Moves a String value for {@code key} from {@code src} to {@code dst},
     * removing the key-value pair from {@code src} if it exists.
     */
    private static void moveStringValue(
            PersistableBundle src, PersistableBundle dst, String key) {
        if (src.containsKey(key)) {
            dst.putString(key, src.getString(key));
            src.remove(key);
        }
    }

    /**
     * Moves an int value for {@code key} from {@code src} to {@code dst},
     * removing the key-value pair from {@code src} if it exists.
     */
    private static void moveIntValue(
            PersistableBundle src, PersistableBundle dst, String key) {
        if (src.containsKey(key)) {
            dst.putInt(key, src.getInt(key));
            src.remove(key);
        }
    }

    private class PccSandboxManagerNativeImpl extends IPccSandboxManagerNative.Stub {
        @Override
        @RequiresNoPermission
        public void writeToAuditLog(@NonNull PersistableBundle bundle) {
            final int callingUid = mInjector.getCallingUid();
            String packageName = mInjector.getNameForUid(mContext, callingUid);
            PrivateComputeStatsLogUtil.logPccWriteToAuditLog(
                    PCC_WRITE_TO_AUDIT_LOG__WRITE_TYPE__NATIVE);
            bundle.putInt(
                    AuditLogBundleKeys.ENTRY_TYPE, AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
            if (!bundle.containsKey(AuditLogBundleKeys.FEATURE)) {
                bundle.putInt(
                        AuditLogBundleKeys.FEATURE, AuditLogDataEntry.FEATURE_UNSET);
            }
            writeToAuditLogInternal(bundle, packageName);
        }
    }

    @Override
    @RequiresNoPermission
    public void onShellCommand(FileDescriptor in, FileDescriptor out, FileDescriptor err,
            String[] args, ShellCallback callback, ResultReceiver resultReceiver) {
        (new Shell()).exec(this, in, out, err, args, callback, resultReceiver);
    }

    private class Shell extends ShellCommand {
        @Override
        @RequiresPermission(anyOf = {
                android.Manifest.permission.INTERACT_ACROSS_USERS,
                android.Manifest.permission.INTERACT_ACROSS_USERS_FULL
        })
        public int onCommand(String cmd) {
            if (cmd == null || "help".equals(cmd) || "-h".equals(cmd) || "--help".equals(cmd)) {
                onHelp();
                return 0;
            }
            final PrintWriter pw = getOutPrintWriter();
            if (!checkCallerIsRootOrShell(pw)) {
                return -1;
            }
            switch (cmd) {
                case "add-allowed-package" -> {
                    final String packageName = getNextArgRequired();
                    if (mInternal != null) {
                        mInternal.addTestAllowedPackage(packageName);
                        pw.println("Added " + packageName + " to allowed packages");
                    }
                    return 0;
                }
                case "remove-allowed-package" -> {
                    final String packageName = getNextArgRequired();
                    if (mInternal != null) {
                        mInternal.removeTestAllowedPackage(packageName);
                        pw.println("Removed " + packageName + " from allowed packages");
                    }
                    return 0;
                }
                case "enable-trust-instrumented-clients" -> {
                    if (mInternal != null) {
                        if (Flags.enablePccFrameworkSupportV2()) {
                            if (peekNextArg() == null) {
                                pw.println("Error: Package name is required.");
                                return -1;
                            }
                            String packageName = getNextArg();
                            mInternal.addTrustedInstrumentedPackage(packageName);
                            pw.println("Enabled trusting instrumented client: " + packageName);
                        } else {
                            mInternal.setTrustInstrumentedClients(true);
                            pw.println("Enabled trusting instrumented clients");
                        }
                    }
                    return 0;
                }
                case "disable-trust-instrumented-clients" -> {
                    if (mInternal != null) {
                        if (Flags.enablePccFrameworkSupportV2()) {
                            if (peekNextArg() == null) {
                                pw.println("Error: Package name is required.");
                                return -1;
                            }
                            String packageName = getNextArg();
                            mInternal.removeTrustedInstrumentedPackage(packageName);
                            pw.println("Disabled trusting instrumented client: " + packageName);
                        } else {
                            mInternal.setTrustInstrumentedClients(false);
                            pw.println("Disabled trusting instrumented clients");
                        }
                    }
                    return 0;
                }
                case "clear-egress-rate-limits" -> {
                    if (!Flags.enablePccAssistantEgress()) {
                        pw.println("Error: Egress validation is not enabled");
                        return -1;
                    }
                    mRateLimiter.clear();
                    if (mContentProtectionHandler != null) {
                        mContentProtectionHandler.resetForTesting();
                    }
                    pw.println("Cleared all egress rate limits");
                    return 0;
                }
                case "end-egress-validation-session" -> {
                    if (!Flags.enablePccAssistantEgress()) {
                        pw.println("Error: Egress validation is not enabled");
                        return -1;
                    }
                    if (peekNextArg() == null) {
                        pw.println("Error: Session ID is required.");
                        return -1;
                    }
                    String sessionIdsArg = getNextArg();
                    int userId = mInjector.getCurrentUser();
                    final String userIdArg = getNextArg();
                    if (userIdArg != null) {
                        try {
                            userId = Integer.parseInt(userIdArg);
                        } catch (NumberFormatException e) {
                            pw.println("Error: Invalid userId format: " + userIdArg);
                            return -1;
                        }
                    }
                    if (mEgressValidationHelper != null) {
                        String[] sessionIds = sessionIdsArg.split(",");
                        for (String sessionId : sessionIds) {
                            mEgressValidationHelper.endSession(userId, sessionId.trim());
                        }
                        pw.println("Ended sessions: " + sessionIdsArg);
                        return 0;
                    }
                    pw.println("Error: EgressValidationHelper not ready");
                    return -1;
                }
                case "clear-egress-reminder-state" -> {
                    int userId;
                    final String userIdArg = getNextArg();
                    if (userIdArg != null) {
                        try {
                            userId = Integer.parseInt(userIdArg);
                        } catch (NumberFormatException e) {
                            pw.println("Error: Invalid userId format: " + userIdArg);
                            return -1;
                        }
                    } else {
                        userId = mInjector.getCurrentUser();
                    }
                    if (mEgressReminderHandler != null) {
                        final long token = Binder.clearCallingIdentity();
                        try {
                            mEgressReminderHandler.getDatabaseHandler().deleteUser(userId);
                        } finally {
                            Binder.restoreCallingIdentity(token);
                        }
                        pw.println("Cleared egress reminder state for user " + userId);
                        return 0;
                    }
                    pw.println("Error: EgressReminderHandler not ready or disabled");
                    return -1;
                }
                case "trigger-egress-reminder" -> {
                    if (getRemainingArgsCount() < 1) {
                        pw.println("Error: Feature name is required.");
                        return -1;
                    }
                    final String featureName = getNextArgRequired();
                    int userId;
                    final String userIdArg = getNextArg();
                    if (userIdArg != null) {
                        try {
                            userId = Integer.parseInt(userIdArg);
                        } catch (NumberFormatException e) {
                            pw.println("Error: Invalid userId format: " + userIdArg);
                            return -1;
                        }
                    } else {
                        userId = mInjector.getCurrentUser();
                    }
                    if (mEgressReminderHandler != null) {
                        final long token = Binder.clearCallingIdentity();
                        try {
                            mEgressReminderHandler.getNotifier().showNotification(
                                    userId, featureName);
                        } finally {
                            Binder.restoreCallingIdentity(token);
                        }
                        pw.println("Triggered egress reminder notification for user " + userId
                                + ", feature " + featureName);
                        return 0;
                    }
                    pw.println("Error: EgressReminderHandler not ready or disabled");
                    return -1;
                }
                case "get-egress-reminder-state" -> {
                    if (getRemainingArgsCount() < 1) {
                        pw.println("Error: Feature name is required.");
                        return -1;
                    }
                    final String featureName = getNextArgRequired();
                    int userId;
                    final String userIdArg = getNextArg();
                    if (userIdArg != null) {
                        try {
                            userId = Integer.parseInt(userIdArg);
                        } catch (NumberFormatException e) {
                            pw.println("Error: Invalid userId format: " + userIdArg);
                            return -1;
                        }
                    } else {
                        userId = mInjector.getCurrentUser();
                    }
                    if (mEgressReminderHandler != null) {
                        final long token = Binder.clearCallingIdentity();
                        try {
                            List<EgressReminderState> states =
                                    mEgressReminderHandler.getDatabaseHandler()
                                            .getReminderStates(userId, featureName);
                            EgressReminderState state = states.isEmpty() ? null : states.get(0);
                            if (state != null) {
                                pw.println("ReminderState: userId=" + state.getUserId()
                                        + ", feature=" + state.getFeatureName()
                                        + ", enabled=" + state.isReminderEnabled()
                                        + ", pending=" + state.isReminderPending()
                                        + ", lastReminder=" + state.getLastReminderTimestamp()
                                        + ", lastEgress=" + state.getLastEgressTimestamp()
                                        + ", componentName=" + state.getComponentName());
                            } else {
                                pw.println("ReminderState: null");
                            }
                        } finally {
                            Binder.restoreCallingIdentity(token);
                        }
                        return 0;
                    }
                    pw.println("Error: EgressReminderHandler not ready or disabled");
                    return -1;
                }
                case "set-egress-reminder-timestamps" -> {
                    if (getRemainingArgsCount() < 3) {
                        pw.println("Error: Feature name and timestamps (reminder, egress)"
                                + " are required.");
                        return -1;
                    }
                    final String featureName = getNextArgRequired();
                    long lastReminder;
                    long lastEgress;
                    try {
                        lastReminder = Long.parseLong(getNextArgRequired());
                        lastEgress = Long.parseLong(getNextArgRequired());
                    } catch (NumberFormatException e) {
                        pw.println("Error: Invalid timestamp format.");
                        return -1;
                    }
                    int userId;
                    final String userIdArg = getNextArg();
                    if (userIdArg != null) {
                        try {
                            userId = Integer.parseInt(userIdArg);
                        } catch (NumberFormatException e) {
                            pw.println("Error: Invalid userId format: " + userIdArg);
                            return -1;
                        }
                    } else {
                        userId = mInjector.getCurrentUser();
                    }
                    if (mEgressReminderHandler != null) {
                        final long token = Binder.clearCallingIdentity();
                        try {
                            mEgressReminderHandler.getDatabaseHandler()
                                    .recordEgress(
                                            userId, featureName, lastEgress, DEFAULT_ASSISTANT);
                            mEgressReminderHandler.getDatabaseHandler()
                                    .recordReminderShown(userId, featureName, lastReminder);
                        } finally {
                            Binder.restoreCallingIdentity(token);
                        }
                        pw.println("Updated egress reminder timestamps for user " + userId
                                + ", feature " + featureName);
                        return 0;
                    }
                    pw.println("Error: EgressReminderHandler not ready or disabled");
                    return -1;
                }
                case "run-reminder-evaluation" -> {
                    if (mEgressReminderHandler != null) {
                        final long token = Binder.clearCallingIdentity();
                        try {
                            mEgressReminderHandler.evaluateReminders();
                        } finally {
                            Binder.restoreCallingIdentity(token);
                        }
                        pw.println("Triggered reminder evaluation");
                        return 0;
                    }
                    pw.println("Error: EgressReminderHandler not ready or disabled");
                    return -1;
                }
                case "audit-all", "audit-start" -> {
                    transitionAuditModeStatus(PccSandboxManager.STATUS_ALL);
                    pw.println("Audit mode status set to ALL");
                    return 0;
                }
                case "audit-limited", "audit-stop" -> {
                    transitionAuditModeStatus(PccSandboxManager.STATUS_LIMITED);
                    pw.println("Audit mode status set to LIMITED");
                    return 0;
                }
                case "audit-off" -> {
                    transitionAuditModeStatus(PccSandboxManager.STATUS_OFF);
                    pw.println("Audit mode status set to OFF");
                    return 0;
                }
                case "read-intelligence-audit-log" -> {
                    // We check if the device is locked to force the user to input their LSKF
                    // when changing users. Otherwise, a user could `am switch-user` to a different
                    // user and read the audit log without unlocking the device for the target user.
                    KeyguardManager keyguardManager =
                            mContext.getSystemService(KeyguardManager.class);
                    if (keyguardManager == null) {
                        pw.println("Error: cannot get KeyguardManager.");
                        return -1;
                    }
                    if (keyguardManager.isDeviceLocked(mInjector.getCurrentUser())) {
                        pw.println("Please unlock your device to read the audit log.");
                        return -1;
                    }

                    boolean auditEnabled = isAuditModeEnabled();
                    if (auditEnabled) {
                        pw.println(
                                "Warning: Audit in progress. Results may be incomplete. Call"
                                    + " 'audit-stop' to save buffers before reading.");
                    }

                    final int userId = mInjector.getCurrentUser();
                    List<AuditLogEntry> entries;
                    if (Flags.enablePccAuditabilityUpdates()) {
                        try {
                            entries = mDatabaseManager.readLogs(userId);
                        } catch (Exception e) {
                            pw.println("Error reading audit logs: " + e.getMessage());
                            return -1;
                        }
                    } else {
                        entries = AuditModeContext.readAuditLogs(
                                mContext, mInjector.getAuditLogFilesDirectory(userId), userId);
                    }
                    if (entries.isEmpty()) {
                        pw.println("No audit logs found for user " + userId);
                        return 0;
                    }
                    pw.println("Found " + entries.size() + " log entries:");
                    DateTimeFormatter formatter =
                            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z")
                                    .withZone(ZoneId.systemDefault());
                    for (AuditLogEntry entry : entries) {
                        Instant instant = Instant.ofEpochMilli(entry.mCurrentTimeMillis);
                        String humanReadableTime = formatter.format(instant);
                        pw.println(
                                "  Entry: realtime_nanos="
                                        + entry.mRealTimeNanos
                                        + " current_time="
                                        + humanReadableTime
                                        + " uid="
                                        + entry.mCallingUid
                                        + " package="
                                        + entry.mCallingPackage);
                        pw.println("    Bundle: " + entry.getBundle().toString());
                    }
                    return 0;
                }
                case "setup-egress-validation-session" -> {
                    if (!Flags.enablePccAssistantEgress()) {
                        pw.println("Error: Egress validation is not enabled");
                        return -1;
                    }
                    int userId = mInjector.getCurrentUser();
                    int count = 1;
                    final String userIdArg = getNextArg();
                    if (userIdArg != null) {
                        try {
                            userId = Integer.parseInt(userIdArg);
                        } catch (NumberFormatException e) {
                            pw.println("Error: Invalid userId format: " + userIdArg);
                            return -1;
                        }
                        final String countArg = getNextArg();
                        if (countArg != null) {
                            try {
                                count = Integer.parseInt(countArg);
                            } catch (NumberFormatException e) {
                                pw.println("Error: Invalid count format: " + countArg);
                                return -1;
                            }
                        }
                    }
                    if (mEgressValidationHelper != null) {
                        for (int i = 0; i < count; i++) {
                            String sessionId = mEgressValidationHelper.startSession();
                            BundleHint hint = new BundleHint.Builder()
                                    .setDataBundle(new Bundle()).build();
                            mEgressValidationHelper.streamHints(
                                    userId, sessionId, List.of(hint));
                            pw.println(sessionId);
                        }
                        return 0;
                    } else {
                        pw.println("Error: EgressValidationHelper not ready");
                        return -1;
                    }
                }
                default -> {
                    return handleDefaultCommands(cmd);
                }
            }
        }

        private boolean checkCallerIsRootOrShell(PrintWriter pw) {
            final int callingUid = mInjector.getCallingUid();
            if (callingUid != Process.ROOT_UID && callingUid != Process.SHELL_UID) {
                pw.println("Error: must be root or shell to use this command");
                return false;
            }
            return true;
        }

        @Override
        public void onHelp() {
            final PrintWriter pw = getOutPrintWriter();
            pw.println("PccSandboxManager commands:");
            pw.println("  help");
            pw.println("    Print this help text.");
            pw.println("  add-allowed-package PACKAGE");
            pw.println("    Add a package to the list of allowed PCC packages for testing.");
            pw.println("  remove-allowed-package PACKAGE");
            pw.println("    Remove a package from the list of allowed PCC packages for testing.");
            if (Flags.enablePccFrameworkSupportV2()) {
                pw.println("  enable-trust-instrumented-clients PACKAGE");
                pw.println("    Temporarily consider instrumented clients as trusted for "
                        + "the given PACKAGE.");
                pw.println("  disable-trust-instrumented-clients PACKAGE");
                pw.println("    Stop considering instrumented clients as trusted for "
                        + "the given PACKAGE.");
            } else {
                pw.println("  enable-trust-instrumented-clients");
                pw.println("    Temporarily consider instrumented clients as trusted.");
                pw.println("  disable-trust-instrumented-clients");
                pw.println("    Stop considering instrumented clients as trusted.");
            }
            pw.println("  setup-egress-validation-session [USER_ID] [COUNT]");
            pw.println("    Create test egress validation session(s).");
            pw.println("  end-egress-validation-session SESSION_IDS [USER_ID]");
            pw.println("    End test egress validation session(s) (comma-separated ID1,ID2).");
            pw.println("  clear-egress-rate-limits");
            pw.println("    Clear all egress rate limits for testing.");
            pw.println("  trigger-egress-reminder FEATURE_NAME [USER_ID]");
            pw.println("    Force trigger showing the PCC egress reminder notification "
                    + "for the feature and user.");
            pw.println("  get-egress-reminder-state FEATURE_NAME [USER_ID]");
            pw.println("    Get the egress reminder state (JSON-like) stored in the database for"
                    + " the feature.");
            pw.println("  set-egress-reminder-timestamps FEATURE_NAME LAST_REMINDER LAST_EGRESS"
                    + " [USER_ID]");
            pw.println("    Update the egress reminder database timestamps (epoch ms) for the"
                    + " feature and user.");
            pw.println("  clear-egress-reminder-state [USER_ID]");
            pw.println("    Clear the egress reminder state in the database for the user.");
            pw.println("  run-reminder-evaluation");
            pw.println("    Force trigger evaluating the reminder database states.");
        }
    }

    /**
     * Starts a non-PCC process for data migration.
     */
    @Override
    @RequiresNoPermission
    public void startNonPccProcessForDataMigration(IMigrationRequestResultReceiver callback) {
        final int callingUid = mInjector.getCallingUid();
        final PackageManager pm = mContext.getPackageManager();
        final String[] packages = pm.getPackagesForUid(callingUid);
        if (packages == null || packages.length == 0) {
            try {
                callback.onError(MigrationException.ERROR_INVOCATION_FAILED,
                        "Could not find package for calling UID " + callingUid);
            } catch (RemoteException e) {
                // Ignore
            }
            return;
        }

        Intent intent = new Intent(DataMigrationToPccService.SERVICE_INTERFACE);
        ResolveInfo resolvedService = null;
        String targetPackage = null;

        int userId = UserHandle.getUserId(callingUid);

        for (String pkg : packages) {
            intent.setPackage(pkg);
            ResolveInfo ri = pm.resolveServiceAsUser(intent, 0, userId);
            if (ri != null && ri.serviceInfo != null) {
                if (pkg.equals(ri.serviceInfo.packageName)) {
                    resolvedService = ri;
                    targetPackage = pkg;
                    break;
                }
            }
        }

        if (resolvedService == null) {
            try {
                callback.onError(MigrationException.ERROR_INVOCATION_FAILED,
                        "No data migration service found for calling package.");
            } catch (RemoteException e) {
                // Ignore
            }
            return;
        }

        // Only non-PCC to PCC data migration is supported.
        if (resolvedService.serviceInfo.shouldRunInPccSandbox()) {
            try {
                callback.onError(MigrationException.ERROR_INVOCATION_FAILED,
                        "Data migration service " + resolvedService.serviceInfo.name
                                + " is marked as a PCC component");
            } catch (RemoteException e) {
                // Ignore
            }
            return;
        }

        if (!android.Manifest.permission.BIND_DATA_MIGRATION_FOR_PRIVATECOMPUTE.equals(
                resolvedService.serviceInfo.permission)) {
            try {
                callback.onError(MigrationException.ERROR_INVOCATION_FAILED,
                        "Service " + resolvedService.serviceInfo.name + " does not require "
                                + "android.permission.BIND_DATA_MIGRATION_FOR_PRIVATECOMPUTE");
            } catch (RemoteException e) {
                // Ignore
            }
            return;
        }

        Intent bindIntent = new Intent(DataMigrationToPccService.SERVICE_INTERFACE);
        bindIntent.setComponent(new ComponentName(targetPackage, resolvedService.serviceInfo.name));

        final long token = Binder.clearCallingIdentity();
        try {
            boolean bound = mContext.bindServiceAsUser(bindIntent,
                    new MigrationServiceConnection(mContext, mInjector, callback),
                    Context.BIND_AUTO_CREATE, UserHandle.getUserHandleForUid(callingUid));
            if (bound) {
                PrivateComputeStatsLogUtil.logPccDataMigrationStateChanged(
                        PCC_DATA_MIGRATION_STATE_CHANGED__MIGRATION_STATE__NON_PCC_DATA_MIGRATION_SERVICE_STARTED);
            } else {
                try {
                    callback.onError(MigrationException.ERROR_INVOCATION_FAILED,
                            "Failed to bind to service");
                } catch (RemoteException e) {
                    // Ignore
                }
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static class MigrationServiceConnection implements ServiceConnection {
        private final Context mContext;
        private final Injector mInjector;
        private final IMigrationRequestResultReceiver mCallback;
        private final AtomicBoolean mIsDone = new AtomicBoolean(false);
        private final Handler mHandler;
        private Runnable mTimeoutRunnable;

        MigrationServiceConnection(Context context, Injector injector,
                IMigrationRequestResultReceiver callback) {
            mContext = context;
            mInjector = injector;
            mCallback = callback;
            mHandler = mInjector.getHandler(BackgroundThread.get().getLooper());
        }

        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            IDataMigrationToPccService migrationService =
                    IDataMigrationToPccService.Stub.asInterface(service);

            // Unbind after a timeout.
            mTimeoutRunnable = () -> reportError(MigrationException.ERROR_TIMEOUT,
                    "Migration timed out");
            mHandler.postDelayed(mTimeoutRunnable,
                    DataMigrationToPccService.MIGRATION_TIMEOUT_MS);

            try {
                migrationService.onMigrationRequested(new IMigrationRequestResultSender.Stub() {
                    @Override
                    @RequiresNoPermission
                    public void sendResult(MigrationRequestResult result) {
                        try {
                            PccBundleSanitizationUtil.sanitizeBundle(result.getExtras());
                        } catch (IllegalArgumentException e) {
                            reportError(MigrationException.ERROR_INVOCATION_FAILED,
                                    "Failed to sanitize bundle: " + e.getMessage());
                            return;
                        }

                        reportResult(result);

                    }
                });
            } catch (RemoteException e) {
                reportError(MigrationException.ERROR_INVOCATION_FAILED,
                        "RemoteException during migration request");
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
        }

        @Override
        public void onBindingDied(ComponentName name) {
            reportError(MigrationException.ERROR_INVOCATION_FAILED, "Binding died");
        }

        @Override
        public void onNullBinding(ComponentName name) {
            reportError(MigrationException.ERROR_INVOCATION_FAILED, "Null binding");
        }

        private void reportResult(MigrationRequestResult result) {
            if (mIsDone.compareAndSet(false, true)) {
                mHandler.removeCallbacks(mTimeoutRunnable);
                try {
                    mCallback.onResult(result);
                } catch (RemoteException e) {
                    // Ignore
                }
                unbind();
            }
        }

        private void reportError(int errorCode, String errorMessage) {
            if (mIsDone.compareAndSet(false, true)) {
                if (mTimeoutRunnable != null) {
                    mHandler.removeCallbacks(mTimeoutRunnable);
                }
                try {
                    mCallback.onError(errorCode, errorMessage);
                } catch (RemoteException e) {
                    // Ignore
                }
                unbind();
            }
        }

        private void unbind() {
            try {
                mContext.unbindService(this);
            } catch (IllegalArgumentException e) {
                // Ignore if already unbound
            }
        }
    }

    @Override
    @RequiresNoPermission
    public void egressData(EgressRequest request, IEgressCallback callback) {
        Trace.traceBegin(
            Trace.TRACE_TAG_SYSTEM_SERVER,
            "PccSandboxManagerServiceImpl#egressData");
        try {
            egressDataInternal(request, callback);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    private void egressDataInternal(EgressRequest request, IEgressCallback callback) {
        Objects.requireNonNull(callback, "IEgressCallback must not be null");
        final int callingUid = mInjector.getCallingUid();
        if (!isCallerPccOrAllowed(callingUid)) {
            throw new SecurityException(
                    "Caller uid "
                            + callingUid
                            + " is not a valid PCC process or allowed package.");
        }
        Objects.requireNonNull(request, "EgressRequest must not be null");
        if (request instanceof AssistantQueryRequest) {
            validateAssistantQueryRequest((AssistantQueryRequest) request, callingUid);
            mExecutorService.execute(
                    () -> {
                        try {
                            egressDataQueryAssistant(
                                    (AssistantQueryRequest) request, callback, callingUid);
                        } catch (Exception e) {
                            Log.e(TAG, "Error during async egress data forwarding", e);
                            notifyError(
                                    callback,
                                    PccEgressException.ERROR_UNKNOWN,
                                    e.getMessage());
                        }
                    });
        } else {
            throw new IllegalArgumentException(
                    "Unsupported EgressRequest type: " + request.getClass().getName());
        }
    }

    private void validateAssistantQueryRequest(AssistantQueryRequest request, int callingUid) {
        Trace.traceBegin(
                Trace.TRACE_TAG_SYSTEM_SERVER,
                "PccSandboxManagerServiceImpl#validateAssistantQueryRequest");
        try {
            validateAssistantQueryRequestInternal(request, callingUid);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    private void validateAssistantQueryRequestInternal(
            AssistantQueryRequest request, int callingUid) {
        final int userId = UserHandle.getUserId(callingUid);
        final String targetPackage = getDefaultAssistantPackage(userId);
        if (targetPackage == null) {
            throw new IllegalArgumentException(
                    "No default assistant package found for user: " + userId);
        }
        if (!isCallerDefaultAssistant(callingUid, targetPackage)) {
            throw new IllegalArgumentException(
                    "Caller UID "
                            + callingUid
                            + " does not contain the user chosen default Assistant: "
                            + targetPackage);
        }
        final AssistantQueryRequest.Query queryPayload =
                Objects.requireNonNull(request.getQuery(), "Query payload must not be null");
        final String sessionId =
                Objects.requireNonNull(
                        queryPayload.getSessionId(), "Session ID must not be null");

        // Validate Query Size Threshold
        final String queryString =
                Objects.requireNonNull(queryPayload.getQueryString(), "Query must not be null");
        if (queryString.getBytes(StandardCharsets.UTF_8).length
                        > MAX_EGRESS_QUERY_SIZE_BYTES) {
            throw new IllegalArgumentException(
                    "Egress query payload size exceeds maximum allowed limit ("
                            + MAX_EGRESS_QUERY_SIZE_BYTES
                            + " bytes).");
        }

        // Consent Validation
        if (!hasUserConsent(userId, targetPackage)) {
            throw new SecurityException(
                    "Egress consent missing for package: " + targetPackage);
        }

        synchronized (mLock) {
            if (isSessionIdConsumed(userId, sessionId)) {
                throw new IllegalArgumentException(
                        "Egress session ID reuse detected: " + sessionId);
            }
            // Rate Limit Validation and Logging (Atomic)
            if (mRateLimiter.getExceededStatusAndMaybeLogAttempt(userId, targetPackage)) {
                throw new IllegalStateException(
                        "Rate limit exceeded for package: " + targetPackage);
            }
            logSessionIdConsumed(userId, sessionId);
        }

        // Validate egress session.
        if (mEgressValidationHelper == null
                || !mEgressValidationHelper.validateSession(userId, sessionId)) {
            throw new IllegalArgumentException(
                    "Egress session validation failed for session: " + sessionId);
        }
    }

    private void egressDataQueryAssistant(
            @NonNull AssistantQueryRequest request,
            @NonNull IEgressCallback callback,
            int callingUid) {
        Trace.traceBegin(
                Trace.TRACE_TAG_SYSTEM_SERVER,
                "PccSandboxManagerServiceImpl#dispatchToEgressReceiverService");
        try {
            egressDataQueryAssistantInternal(request, callback, callingUid);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    private void egressDataQueryAssistantInternal(
            @NonNull AssistantQueryRequest request,
            @NonNull IEgressCallback callback,
            int callingUid) {
        final int userId = UserHandle.getUserId(callingUid);
        final String sessionId = request.getQuery().getSessionId();
        final String targetPackage = getDefaultAssistantPackage(userId);
        if (targetPackage == null) {
            Log.e(TAG, "No default assistant package found for user: " + userId);
            removeSessionIdAndNotifyError(
                    userId,
                    sessionId,
                    callback,
                    new PccEgressException(
                            PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST,
                            "No default assistant package found for user: " + userId));
            return;
        }

        if (Flags.enableIntentClassification()) {
            // Fail-closed security guarantee: If Content Protection screening throws an
            // exception (e.g. inference timeout exceeding SCAN_CONTENT_TIMEOUT_MS or service
            // failure), we reject the egress request to prevent unverified data from leaving
            // the PCC sandbox.
            try {
                ContentProtectionResponse response = scanContentProtection(request, userId);

                if (response == null) {
                    removeSessionIdAndNotifyError(
                            userId,
                            sessionId,
                            callback,
                            new PccEgressException(
                                    PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST,
                                    "Content protection setup is unavailable"));
                    return;
                }
                if (response.isSensitive()) {
                    Log.i(
                            TAG,
                            "Egress rejected: sensitive content category="
                                    + response.getDetectedCategories());
                    PccEgressException error =
                            new PccEgressException(
                                    PccEgressException.ERROR_CONTENT_SENSITIVE,
                                    "Egress rejected: sensitive content detected",
                                    mContentProtectionHandler.toSensitiveCategoryInfo(
                                            response));
                    removeSessionIdAndNotifyError(userId, sessionId, callback, error);
                    return;
                }
            } catch (Exception e) {
                // Fail-closed rejection: if any exception occurs during the Content Protection
                // check (such as timeouts, service failures, or interrupted waits), we reject
                // egress immediately so unclassified queries are never delivered to the proxy.
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                Log.e(TAG, "Error during content protection check; failing closed", e);
                removeSessionIdAndNotifyError(
                        userId,
                        sessionId,
                        callback,
                        new PccEgressException(
                                PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST,
                                "Error during content protection check: " + e.getMessage()));
                return;
            }
        }

        bindAndForwardToProxy(targetPackage, request, callback, callingUid, userId);
    }

    private ContentProtectionResponse scanContentProtection(
            @NonNull AssistantQueryRequest request, int userId) throws Exception {
        Trace.traceBegin(
                Trace.TRACE_TAG_SYSTEM_SERVER,
                "PccSandboxManagerServiceImpl#scanContentProtection");
        try {
            return mContentProtectionHandler.scanContentProtection(request, userId);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    private void removeSessionIdAndNotifyError(
            int userId,
            @NonNull String sessionId,
            @NonNull IEgressCallback callback,
            @NonNull PccEgressException error) {
        removeSessionIdConsumed(userId, sessionId);
        notifyError(callback, error);
    }

    private boolean isSessionIdConsumed(int userId, @NonNull String sessionId) {
        synchronized (mLock) {
            final Set<String> consumedIds = mConsumedSessionIdsPerUser.get(userId);
            return consumedIds != null && consumedIds.contains(sessionId);
        }
    }

    private void logSessionIdConsumed(int userId, @NonNull String sessionId) {
        synchronized (mLock) {
            Set<String> consumedIds = mConsumedSessionIdsPerUser.get(userId);
            if (consumedIds == null) {
                consumedIds =
                        Collections.newSetFromMap(
                                new LinkedHashMap<String, Boolean>(
                                        SESSION_ID_CACHE_INITIAL_CAPACITY,
                                        SESSION_ID_CACHE_LOAD_FACTOR,
                                        true) {
                                    @Override
                                    protected boolean removeEldestEntry(
                                            Map.Entry<String, Boolean> eldest) {
                                        return size() > SESSION_ID_CACHE_MAX_CAPACITY;
                                    }
                                });
                mConsumedSessionIdsPerUser.put(userId, consumedIds);
            }
            consumedIds.add(sessionId);
        }
    }

    void removeSessionIdConsumed(int userId, @NonNull String sessionId) {
        synchronized (mLock) {
            final Set<String> consumedIds = mConsumedSessionIdsPerUser.get(userId);
            if (consumedIds != null) {
                consumedIds.remove(sessionId);
            }
        }
    }

    @Nullable
    private String getDefaultAssistantPackage(int userId) {
        final long token = Binder.clearCallingIdentity();
        try {
            final RoleManager roleManager = mContext.getSystemService(RoleManager.class);
            if (roleManager != null) {
                final List<String> holders =
                        roleManager.getRoleHoldersAsUser(
                                RoleManager.ROLE_ASSISTANT, UserHandle.of(userId));
                if (holders != null && !holders.isEmpty()) {
                    return holders.get(0);
                }
            }
            return null;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    boolean isCallerDefaultAssistant(int callingUid, String defaultAssistant) {
        final String[] packages = mContext.getPackageManager().getPackagesForUid(callingUid);
        if (packages == null || packages.length == 0) {
            Log.e(TAG, "No packages found for UID: " + callingUid);
            return false;
        }
        for (String packageName : packages) {
            if (packageName.equals(defaultAssistant)) {
                return true;
            }
        }
        Log.e(
                TAG,
                "Caller UID "
                        + callingUid
                        + " does not contain the user chosen default Assistant: "
                        + defaultAssistant);
        return false;
    }

    boolean hasUserConsent(int userId, @NonNull String packageName) {
        if (!android.service.personalcontext.Flags.allowUnderstanderRegistration()) {
            return true;
        }
        final long token = Binder.clearCallingIdentity();
        try {
            final Context userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);
            final UnderstanderSettings understanderSettings =
                    new UnderstanderSettings(userContext);
            final ComponentName understanderComponent =
                    understanderSettings.getUnderstanderFromPackage(packageName);
            if (understanderComponent == null) {
                return false;
            }
            return understanderSettings.isUnderstanderEnabled(understanderComponent);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private void bindAndForwardToProxy(
            @NonNull String targetPackage,
            @NonNull EgressRequest request,
            @NonNull IEgressCallback callback,
            int callingUid,
            int userId) {
        final EgressReceiverServiceConnection connection =
                EgressReceiverServiceConnection.getOrCreateConnection(
                        mContext, targetPackage, userId, this, mRateLimiter);
        connection.enqueueRequest(request, callback, callingUid);
        if (mEgressReminderHandler != null) {
            if (request instanceof AssistantQueryRequest) {
                mEgressReminderHandler.reportEgress(
                        userId, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE, targetPackage);
            }
        }
    }

    static void notifyError(@NonNull IEgressCallback callback, @NonNull PccEgressException error) {
        try {
            callback.onError(error);
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to notify error callback", e);
        }
    }

    static void notifyError(@NonNull IEgressCallback callback, int statusCode) {
        try {
            callback.onError(new PccEgressException(statusCode));
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to notify error callback", e);
        }
    }

    static void notifyError(@NonNull IEgressCallback callback, int statusCode, String message) {
        try {
            callback.onError(new PccEgressException(statusCode, message));
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to notify error callback", e);
        }
    }

    private boolean isCallerPccOrAllowed(int callingUid) {
        if (Process.isPrivateComputeCoreUid(callingUid)) {
            return true;
        }
        final String packageName = mContext.getPackageManager().getNameForUid(callingUid);
        if (packageName == null) {
            return false;
        }
        final int userId = UserHandle.getUserId(callingUid);
        return isPccAllowedPackage(packageName, userId);
    }

    @Override
    @EnforcePermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    public void getAuditLogData(
            @NonNull AuditLogDataQuery query, @NonNull IAuditLogDataCallback callback) {
        super.getAuditLogData_enforcePermission();
        Objects.requireNonNull(query, "AuditLogDataQuery must not be null");
        Objects.requireNonNull(callback, "callback must not be null");

        final int callingUid = mInjector.getCallingUid();
        final int userId = UserHandle.getUserId(callingUid);
        // Enforce Screen Lock keyguard security constraints
        KeyguardManager keyguardManager = mContext.getSystemService(KeyguardManager.class);
        if (keyguardManager == null || keyguardManager.isDeviceLocked(userId)) {
            throw new SecurityException("Please unlock your device to access settings audit data.");
        }

        // Offload the file I/O to the background executor
        mExecutorService.execute(
                () -> {
                    List<AuditLogDataEntry> results;
                    try {
                        results = readAuditLogDataEntries(userId, query);
                    } catch (Exception e) {
                        try {
                            callback.onFailure(new ParcelableException(e));
                        } catch (RemoteException re) {
                            // Client died, safe to ignore
                        }
                        return;
                    }
                    try {
                        callback.onResult(new ParceledListSlice<>(results));
                    } catch (RemoteException re) {
                        // Client died, safe to ignore
                    }
                });
    }

    @Override
    @EnforcePermission(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE)
    public void clearAuditLogs(@Nullable IResultCallback callback) {
        super.clearAuditLogs_enforcePermission();
        if (!Flags.enablePccAuditabilityUpdates()) {
            throw new UnsupportedOperationException(
                    "Flag enable_pcc_auditability_updates is disabled");
        }
        final int callingUid = mInjector.getCallingUid();
        final int userId = UserHandle.getUserId(callingUid);
        // Enforce Screen Lock keyguard security constraints
        KeyguardManager keyguardManager = mContext.getSystemService(KeyguardManager.class);
        if (keyguardManager == null || keyguardManager.isDeviceLocked(userId)) {
            throw new SecurityException("Please unlock your device to clear settings audit data.");
        }

        mExecutorService.execute(
                () -> {
                    try {
                        AuditModeContext contextToStop = null;
                        synchronized (mAuditModeLock) {
                            contextToStop = mAuditModeContexts.get(userId);
                            if (contextToStop != null) {
                                mAuditModeContexts.remove(userId);
                            }
                        }

                        if (contextToStop != null) {
                            contextToStop.clearDatabaseAndVacuum();
                            contextToStop.stopAuditing();
                        } else {
                            mDatabaseManager.clearAndVacuumAsync(userId);
                        }
                        mInjector.deleteAuditLogFilesFlatFiles(userId);
                        if (callback != null) {
                            try {
                                callback.onSuccess();
                            } catch (RemoteException re) {
                                Slog.e(TAG, "Failed to invoke callback", re);
                            }
                        }
                    } catch (Exception e) {
                        Log.i(TAG, "Failed to clear audit logs", e);
                        if (callback != null) {
                            try {
                                callback.onFailure(new ParcelableException(e));
                            } catch (RemoteException re) {
                                Slog.e(TAG, "Failed to invoke callback", re);
                            }
                        }
                    }
                });
    }

    @Override
    @EnforcePermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    public int getAuditModeStatus() {
        super.getAuditModeStatus_enforcePermission();
        if (!Flags.enablePccAuditabilityUpdates()) {
            throw new UnsupportedOperationException(
                    "Flag enable_pcc_auditability_updates is disabled");
        }
        return mInjector.getAuditModeStatus();
    }

    @Override
    @EnforcePermission(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE)
    public void setAuditModeStatus(int status, @Nullable IResultCallback callback) {
        super.setAuditModeStatus_enforcePermission();
        if (!Flags.enablePccAuditabilityUpdates()) {
            throw new UnsupportedOperationException(
                    "Flag enable_pcc_auditability_updates is disabled");
        }
        final int callingUid = mInjector.getCallingUid();
        final int userId = UserHandle.getUserId(callingUid);
        // Enforce Screen Lock keyguard security constraints
        KeyguardManager keyguardManager = mContext.getSystemService(KeyguardManager.class);
        if (keyguardManager == null || keyguardManager.isDeviceLocked(userId)) {
            throw new SecurityException(
                    "Please unlock your device to modify settings audit mode status.");
        }
        if (status != PccSandboxManager.STATUS_OFF
                && status != PccSandboxManager.STATUS_LIMITED
                && status != PccSandboxManager.STATUS_ALL) {
            throw new IllegalArgumentException("Invalid audit status: " + status);
        }
        mExecutorService.execute(
                () -> {
                    try {
                        transitionAuditModeStatus(status);
                    } catch (Exception e) {
                        if (callback != null) {
                            try {
                                callback.onFailure(new ParcelableException(e));
                            } catch (RemoteException re) {
                                Slog.e(TAG, "Failed to invoke callback", re);
                            }
                        }
                        return;
                    }
                    if (callback != null) {
                        try {
                            callback.onSuccess();
                        } catch (RemoteException re) {
                            Slog.e(TAG, "Failed to invoke callback", re);
                        }
                    }
                });
    }

    private void transitionAuditModeStatus(int status) {
        boolean shouldClearAndVacuum = false;
        boolean shouldSchedulePostFullAuditCleanup = false;
        boolean shouldCancelAuditCleanup = false;
        synchronized (mAuditModeLock) {
            int previousStatus = mInjector.getAuditModeStatus();
            mInjector.setAuditModeStatus(status);
            if (Flags.enablePccAuditabilityUpdates()) {
                if (status == PccSandboxManager.STATUS_OFF) {
                    shouldCancelAuditCleanup = true;
                    if (previousStatus != PccSandboxManager.STATUS_OFF) {
                        shouldClearAndVacuum = true;
                    }
                } else if (status == PccSandboxManager.STATUS_ALL) {
                    shouldCancelAuditCleanup = true;
                } else if (previousStatus == PccSandboxManager.STATUS_ALL
                        && status == PccSandboxManager.STATUS_LIMITED) {
                    shouldSchedulePostFullAuditCleanup = true;
                }
            }
            if (status == PccSandboxManager.STATUS_OFF) {
                stopAudit();
                if (!Flags.enablePccAuditabilityUpdates()) {
                    final long token = Binder.clearCallingIdentity();
                    try {
                        rescheduleAuditLogCleanup();
                    } finally {
                        Binder.restoreCallingIdentity(token);
                    }
                }
            }
        }
        if (shouldClearAndVacuum) {
            clearAndVacuumForAllUsers();
        }
        if (shouldCancelAuditCleanup) {
            final long token = Binder.clearCallingIdentity();
            try {
                cancelAuditLogCleanup();
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
        if (shouldSchedulePostFullAuditCleanup) {
            final long token = Binder.clearCallingIdentity();
            try {
                schedulePostFullAuditCleanup();
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
        notifyAuditModeStatusListeners(status);
    }

    @Override
    @EnforcePermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    public void registerAuditModeStatusListener(IAuditModeStatusListener listener) {
        super.registerAuditModeStatusListener_enforcePermission();
        if (!Flags.enablePccAuditabilityUpdates()) {
            throw new UnsupportedOperationException(
                    "Flag enable_pcc_auditability_updates is disabled");
        }
        mAuditModeStatusListeners.register(listener);
    }

    @Override
    @EnforcePermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    public void unregisterAuditModeStatusListener(IAuditModeStatusListener listener) {
        super.unregisterAuditModeStatusListener_enforcePermission();
        if (!Flags.enablePccAuditabilityUpdates()) {
            throw new UnsupportedOperationException(
                    "Flag enable_pcc_auditability_updates is disabled");
        }
        mAuditModeStatusListeners.unregister(listener);
    }

    private void notifyAuditModeStatusListeners(int status) {
        int i = mAuditModeStatusListeners.beginBroadcast();
        while (i > 0) {
            i--;
            try {
                mAuditModeStatusListeners.getBroadcastItem(i).onAuditModeStatusChanged(status);
            } catch (RemoteException e) {
                // Ignore failure; RemoteCallbackList handles cleanup.
            }
        }
        mAuditModeStatusListeners.finishBroadcast();
    }

    @Override
    @EnforcePermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    public void exportAuditLogData(
            @NonNull ParcelFileDescriptor targetPfd, @Nullable IResultCallback callback) {
        super.exportAuditLogData_enforcePermission();
        Objects.requireNonNull(targetPfd, "targetPfd must not be null");
        boolean success = false;
        try {
            if (!Flags.enablePccAuditabilityUpdates()) {
                if (callback != null) {
                    try {
                        callback.onFailure(
                                new ParcelableException(
                                        new UnsupportedOperationException(
                                                "Flag enable_pcc_auditability_updates is"
                                                        + " disabled")));
                    } catch (RemoteException re) {
                        Slog.e(TAG, "Failed to invoke callback", re);
                    }
                }
                return;
            }

            final int callingUid = mInjector.getCallingUid();
            final int userId = UserHandle.getUserId(callingUid);
            // Enforce Screen Lock keyguard security constraints
            KeyguardManager keyguardManager = mContext.getSystemService(KeyguardManager.class);
            if (keyguardManager == null || keyguardManager.isDeviceLocked(userId)) {
                throw new SecurityException(
                        "Please unlock your device to export settings audit data.");
            }

            mIoExecutorService.execute(
                    () -> {
                        try (BufferedWriter writer =
                                new BufferedWriter(
                                        new OutputStreamWriter(
                                                new ParcelFileDescriptor.AutoCloseOutputStream(
                                                        targetPfd),
                                                StandardCharsets.UTF_8))) {
                            mDatabaseManager.exportToJson(userId, writer);
                        } catch (Exception e) {
                            if (callback != null) {
                                try {
                                    callback.onFailure(new ParcelableException(e));
                                } catch (RemoteException re) {
                                    Slog.e(TAG, "Failed to invoke callback", re);
                                }
                            }
                            return;
                        }
                        if (callback != null) {
                            try {
                                callback.onSuccess();
                            } catch (RemoteException re) {
                                Slog.e(TAG, "Failed to invoke callback", re);
                            }
                        }
                    });
            success = true;
        } finally {
            if (!success) {
                try {
                    targetPfd.close();
                } catch (IOException e) {
                    Log.i(TAG, "Could not close ParcelFileDescriptor", e);
                }
            }
        }
    }

    /**
     * Reads audit log entries from flat files for a specific user and filters them based on query.
     *
     * @param userId The user ID for whom to read the audit logs.
     * @param query Specifies filtering and pagination criteria:
     *     <ul>
     *       <li>{@code query.getAuditedPackageName()}: If provided, filters logs by calling package
     *           name. If null or empty, returns logs across all packages for the user.
     *       <li>{@code query.getMaxNumberOfEntries()}: If provided, returns at most that many
     *           entries.
     *     </ul>
     *
     * @return A list of {@link AuditLogDataEntry} matching the criteria, in chronological order
     *     (oldest first).
     */
    private List<AuditLogDataEntry> readAuditLogDataEntries(int userId, AuditLogDataQuery query) {
        if (!Flags.enablePccAuditabilityUpdates()) {
            throw new UnsupportedOperationException("Flat files not supported");
        }
        return mDatabaseManager.readDataEntries(userId, query);
    }

    @Override
    @EnforcePermission(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA)
    public void getAuditLogMetadata(@NonNull IAuditLogMetadataCallback callback) {
        super.getAuditLogMetadata_enforcePermission();
        if (!Flags.enablePccAuditabilityUpdates()) {
            throw new UnsupportedOperationException(
                    "Flag enable_pcc_auditability_updates is disabled");
        }
        Objects.requireNonNull(callback, "callback must not be null");

        final int callingUid = mInjector.getCallingUid();
        final int userId = UserHandle.getUserId(callingUid);
        // Enforce Screen Lock keyguard security constraints
        KeyguardManager keyguardManager = mContext.getSystemService(KeyguardManager.class);
        if (keyguardManager == null || keyguardManager.isDeviceLocked(userId)) {
            throw new SecurityException(
                    "Please unlock your device to access settings audit metadata.");
        }

        // Offload the file I/O to the background executor
        mExecutorService.execute(
                () -> {
                    AuditLogMetadata metadata;
                    try {
                        metadata = readAuditLogMetadata(userId);
                    } catch (Exception e) {
                        try {
                            callback.onFailure(new ParcelableException(e));
                        } catch (RemoteException re) {
                            // Client died, safe to ignore
                        }
                        return;
                    }
                    try {
                        callback.onResult(metadata);
                    } catch (RemoteException re) {
                        // Client died, safe to ignore
                    }
                });
    }

    private AuditLogMetadata readAuditLogMetadata(int userId) {
        if (!Flags.enablePccAuditabilityUpdates()) {
            return new AuditLogMetadata.Builder()
                    .setLastAuditTimestampMillis(0)
                    .setDatabaseSizeBytes(0)
                    .build();
        }

        long dbSize = 0;
        long lastTimestamp = 0;
        try {
            lastTimestamp = mDatabaseManager.getLastEntryTimestamp(userId);
            dbSize = mDatabaseManager.getDatabaseSizeBytes(userId);
        } catch (Exception e) {
            Log.e(TAG, "Failed to read audit log metadata from database", e);
        }

        return new AuditLogMetadata.Builder()
                .setLastAuditTimestampMillis(lastTimestamp)
                .setDatabaseSizeBytes(dbSize)
                .build();
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    void onPeriodicCleanup() {
        if (mEgressValidationHelper != null) {
            mEgressValidationHelper.pruneStaleData();
        }
        if (mContentProtectionHandler != null) {
            var unused = mContentProtectionHandler.initializeContentProtectionModel();
        }
        if (mEgressReminderHandler != null) {
            mEgressReminderHandler.evaluateReminders();
        }
    }

    @Nullable
    EgressReminderHandler getEgressReminderHandler() {
        return mEgressReminderHandler;
    }

    void scheduleCleanupJob() {
        final JobScheduler jobScheduler = mContext.getSystemService(JobScheduler.class);
        if (jobScheduler == null) {
            Log.w(TAG, "JobScheduler not available");
            return;
        }

        final JobScheduler namespacedScheduler =
                jobScheduler.forNamespace("com.android.server.privatecompute.egress_validation");

        if (namespacedScheduler.getPendingJob(1) != null) {
            Log.d(TAG, "Cleanup job already scheduled, skipping rescheduling.");
            return;
        }

        final ComponentName componentName =
                new ComponentName(mContext, PccEgressPeriodicService.class);
        final JobInfo jobInfo =
                new JobInfo.Builder(1, componentName)
                        .setPeriodic(TimeUnit.HOURS.toMillis(12))
                        .setRequiresCharging(true)
                        .setRequiresDeviceIdle(true)
                        .build();

        final int result = namespacedScheduler.schedule(jobInfo);
        if (result == JobScheduler.RESULT_SUCCESS) {
            Log.d(TAG, "Cleanup job scheduled successfully.");
        } else {
            Log.w(TAG, "Failed to schedule cleanup job.");
        }
    }

    void onUserUnlocked(@UserIdInt int userId) {
        mExecutorService.execute(
                () -> {
                    if (!Flags.enablePccAuditabilityUpdates()) {
                        clearAuditFlatFilesForUser(userId);
                    }
                    mContentProtectionHandler.onUserUnlocked(userId);
                });
    }
}
